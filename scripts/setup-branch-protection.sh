#!/usr/bin/env bash
# One-time repository setup: required checks, auto-merge, merge hygiene.
# Needs an authenticated gh with admin rights on the repository.
# Usage: bash setup-branch-protection.sh <owner> <repo>
set -euo pipefail

OWNER="${1:?owner}"
REPO="${2:?repo}"
BRANCH="${3:-main}"

echo "== 1. Repo settings =="
gh api -X PATCH "repos/$OWNER/$REPO" \
  -F allow_auto_merge=true \
  -F allow_squash_merge=true \
  -F allow_merge_commit=false \
  -F allow_rebase_merge=false \
  -F delete_branch_on_merge=true \
  -F allow_update_branch=true >/dev/null
echo "auto-merge on, squash only, branch cleanup on"

echo "== 2. Private vulnerability reporting =="
gh api -X PUT "repos/$OWNER/$REPO/private-vulnerability-reporting" >/dev/null 2>&1 \
  && echo "enabled" || echo "skipped (already on or not available)"

echo "== 3. Collect check contexts from the latest commit on $BRANCH =="
SHA=$(gh api "repos/$OWNER/$REPO/commits/$BRANCH" --jq .sha)
# Path-filtered checks and deployment checks must not block merges: a skipped
# workflow never reports success, and a Pages deployment is not a code gate.
CONTEXTS=$(gh api "repos/$OWNER/$REPO/commits/$SHA/check-runs?per_page=100" \
  --jq '[.check_runs[] | select(.conclusion != "skipped") | .name | select(test("Cloudflare Pages") | not)] | unique | .[]' \
  | sed 's/.*/"&"/' | paste -sd, -)
# Override with REQUIRED_CHECKS='["name", ...]' when the list needs to be explicit.
if [ -n "${REQUIRED_CHECKS:-}" ]; then CONTEXTS="$REQUIRED_CHECKS"; fi
if [ -z "$CONTEXTS" ]; then
  echo "No check runs found on $SHA. Run CI once, then re-run this script." >&2
  exit 1
fi
echo "contexts: $CONTEXTS"

echo "== 4. Branch protection =="
BODY=$(jq -n --argjson contexts "[$CONTEXTS]" '{
  required_status_checks: {strict: true, contexts: $contexts},
  enforce_admins: true,
  required_pull_request_reviews: {required_approving_review_count: 0, dismiss_stale_reviews: true},
  restrictions: null,
  allow_force_pushes: false,
  allow_deletions: false,
  required_conversation_resolution: true
}')
printf '%s' "$BODY" | gh api -X PUT "repos/$OWNER/$REPO/branches/$BRANCH/protection" --input - >/dev/null
echo "protection set: PR required, required checks, no force push, no deletion"

echo "== 5. Verify =="
gh api "repos/$OWNER/$REPO/branches/$BRANCH/protection" \
  --jq '{strict: .required_status_checks.strict, checks: .required_status_checks.contexts, pr_required: (.required_pull_request_reviews != null), force_push: .allow_force_pushes.enabled, deletions: .allow_deletions.enabled}'
