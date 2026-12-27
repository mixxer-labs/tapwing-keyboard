// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ime


internal data class AutoLearnedRecord(
    val targetWord: String,
    val previousWord: String?,
    val previousTwoWord: String?,
    val appPackage: String?
)

internal fun TextInputCoordinator.currentVoiceCommitSnapshotImpl(): VoiceCommitSnapshot? =
    voiceCommitDiffTracker.currentSnapshot()


internal fun TextInputCoordinator.clearVoiceCommitSnapshotImpl() {
    voiceCommitDiffTracker.clear()
    lastVoiceDiffLearningAllowed = false
}


internal fun TextInputCoordinator.isVoiceDiffAllowedImpl(host: TextInputHost): Boolean {
    val editor = host.editorSnapshot
    val prefs = host.currentPrefs
    val allowed = prefs.learningEnabled &&
        !prefs.incognitoMode &&
        !editor.privateEditor &&
        editor.languageToolsAllowed
    lastVoiceDiffLearningAllowed = allowed
    if (!allowed) {
        voiceCommitDiffTracker.clear()
    }
    return allowed
}


internal fun TextInputCoordinator.captureVoiceCommitSnapshotImpl(
    host: TextInputHost,
    target: TextTarget,
    committedText: String
) {
    if (!isVoiceDiffAllowed(host)) return
    val clean = committedText.trim()
    if (clean.isEmpty()) {
        voiceCommitDiffTracker.clear()
        return
    }
    val endOffset = target.getSelectionStart()
    val trailingWs = committedText.length - committedText.trimEnd().length
    val adjustedEnd = endOffset?.let { (it - trailingWs).coerceAtLeast(0) }
    val adjustedStart = adjustedEnd?.let { (it - clean.length).coerceAtLeast(0) }
    voiceCommitDiffTracker.capture(
        committedText = clean,
        editorGeneration = host.editorSnapshot.generation,
        anchorStartOffset = adjustedStart,
        anchorEndOffset = adjustedEnd,
        learningEnabled = host.currentPrefs.learningEnabled,
        incognitoMode = host.currentPrefs.incognitoMode,
        privateEditor = host.editorSnapshot.privateEditor,
        languageToolsAllowed = host.editorSnapshot.languageToolsAllowed
    )
}


internal fun TextInputCoordinator.readVoiceDiffCandidateImpl(host: TextInputHost, target: TextTarget): String? {
    if (!isVoiceDiffAllowed(host)) return null
    val snap = voiceCommitDiffTracker.currentSnapshot() ?: return null
    val surrounding = target.getSurroundingSnapshot(beforeChars = 600, afterChars = 300)
    return VoiceCommitDiffTracker.extractEditedBlockCandidate(
        snapshot = snap,
        beforeCursor = surrounding.before,
        afterCursor = surrounding.after,
        currentSelStart = target.getSelectionStart()
    )
}


internal fun TextInputCoordinator.recordVoiceCommitManualEditImpl(host: TextInputHost, target: TextTarget) {
    if (!isVoiceDiffAllowed(host) || !voiceCommitDiffTracker.hasSnapshot()) return
    val observed = readVoiceDiffCandidate(host, target)
    voiceCommitDiffTracker.markManualEdit(
        observedText = observed,
        editorGeneration = host.editorSnapshot.generation,
        learningEnabled = host.currentPrefs.learningEnabled,
        incognitoMode = host.currentPrefs.incognitoMode,
        privateEditor = host.editorSnapshot.privateEditor,
        languageToolsAllowed = host.editorSnapshot.languageToolsAllowed
    )
}


internal fun TextInputCoordinator.observeVoiceCommitTextImpl(host: TextInputHost, target: TextTarget) {
    if (!isVoiceDiffAllowed(host) || !voiceCommitDiffTracker.isDirty()) return
    val observed = readVoiceDiffCandidate(host, target)
    voiceCommitDiffTracker.observeEditedText(
        observedText = observed,
        editorGeneration = host.editorSnapshot.generation,
        learningEnabled = host.currentPrefs.learningEnabled,
        incognitoMode = host.currentPrefs.incognitoMode,
        privateEditor = host.editorSnapshot.privateEditor,
        languageToolsAllowed = host.editorSnapshot.languageToolsAllowed
    )
}


internal fun TextInputCoordinator.maybeEmitVoiceCommitDiffImpl(
    host: TextInputHost,
    target: TextTarget,
    reason: VoiceCommitDiffReason,
    requireDirty: Boolean = true
): VoiceCommitDiffEvent? {
    if (!isVoiceDiffAllowed(host) || !voiceCommitDiffTracker.hasSnapshot()) return null
    if (requireDirty && !voiceCommitDiffTracker.isDirty()) return null
    val candidate = readVoiceDiffCandidate(host, target).orEmpty()
    val event = voiceCommitDiffTracker.triggerDiffIfChanged(
        editedText = candidate,
        reason = reason,
        editorGeneration = host.editorSnapshot.generation,
        learningEnabled = host.currentPrefs.learningEnabled,
        incognitoMode = host.currentPrefs.incognitoMode,
        privateEditor = host.editorSnapshot.privateEditor,
        languageToolsAllowed = host.editorSnapshot.languageToolsAllowed,
        requireDirty = requireDirty,
        clearAfterEmit = true
    )
    if (event != null) {
        onVoiceCommitDiff?.invoke(event)
    }
    return event
}


internal fun TextInputCoordinator.flushObservedVoiceCommitDiffImpl(reason: VoiceCommitDiffReason): VoiceCommitDiffEvent? {
    val allowed = lastVoiceDiffLearningAllowed
    lastVoiceDiffLearningAllowed = false
    val event = voiceCommitDiffTracker.flushObserved(
        reason = reason,
        learningEnabled = allowed,
        incognitoMode = !allowed,
        privateEditor = !allowed,
        languageToolsAllowed = allowed
    )
    if (event != null) {
        onVoiceCommitDiff?.invoke(event)
    }
    return event
}

