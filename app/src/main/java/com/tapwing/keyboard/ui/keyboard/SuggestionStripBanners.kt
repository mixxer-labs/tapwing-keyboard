// SPDX-License-Identifier: GPL-3.0-or-later

package com.tapwing.keyboard.ui.keyboard

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tapwing.keyboard.R
import com.tapwing.keyboard.clipboard.RecentScreenshot
import com.tapwing.keyboard.ui.theme.LocalTapwingKeyboardColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext


@Composable
internal fun VoiceOneClickDownloadBanner(
    bannerState: VoiceBannerDownloadState,
    hapticEnabled: Boolean,
    onStartDownload: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDismiss: (String) -> Unit,
    onOpenSettings: () -> Unit
) {
    val view = LocalView.current
    val containerColor = when (bannerState) {
        is VoiceBannerDownloadState.Error -> MaterialTheme.colorScheme.errorContainer
        is VoiceBannerDownloadState.Installed -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when (bannerState) {
        is VoiceBannerDownloadState.Error -> MaterialTheme.colorScheme.onErrorContainer
        is VoiceBannerDownloadState.Installed -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when (bannerState) {
                    is VoiceBannerDownloadState.Installed -> {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    is VoiceBannerDownloadState.Error -> {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    else -> Unit
                }
                val labelText = when (bannerState) {
                    is VoiceBannerDownloadState.Idle -> stringResource(
                        R.string.voice_strip_missing_model_fmt,
                        bannerState.displayName,
                        bannerState.approxSizeMb
                    )
                    is VoiceBannerDownloadState.Downloading -> stringResource(
                        R.string.voice_banner_downloading_fmt,
                        bannerState.displayName,
                        bannerState.percent
                    )
                    is VoiceBannerDownloadState.Extracting -> stringResource(
                        R.string.voice_banner_extracting_fmt,
                        bannerState.displayName
                    )
                    is VoiceBannerDownloadState.Installed -> stringResource(
                        R.string.voice_banner_installed_fmt,
                        bannerState.displayName
                    )
                    is VoiceBannerDownloadState.Error -> stringResource(
                        R.string.voice_banner_error_fmt,
                        bannerState.displayName
                    )
                }
                Text(
                    text = labelText,
                    color = contentColor,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                when (bannerState) {
                    is VoiceBannerDownloadState.Idle -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onStartDownload(bannerState.modelId)
                                }
                        ) {
                            Text(
                                text = stringResource(R.string.voice_strip_download_btn),
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onOpenSettings()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = stringResource(R.string.nav_voice_typing),
                                tint = contentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onDismiss(bannerState.modelId)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_close),
                                tint = contentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    is VoiceBannerDownloadState.Downloading -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = contentColor.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onCancelDownload(bannerState.modelId)
                                }
                        ) {
                            Text(
                                text = stringResource(R.string.voice_banner_cancel),
                                color = contentColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    is VoiceBannerDownloadState.Extracting -> Unit
                    is VoiceBannerDownloadState.Installed -> {
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onDismiss(bannerState.modelId)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_close),
                                tint = contentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    is VoiceBannerDownloadState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onStartDownload(bannerState.modelId)
                                }
                        ) {
                            Text(
                                text = stringResource(R.string.voice_banner_retry),
                                color = MaterialTheme.colorScheme.onPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 2.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    view.tapHaptic(hapticEnabled)
                                    onDismiss(bannerState.modelId)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_close),
                                tint = contentColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
            val activeProgress = when (bannerState) {
                is VoiceBannerDownloadState.Downloading -> bannerState.progress
                is VoiceBannerDownloadState.Extracting -> bannerState.progress
                else -> null
            }
            if (activeProgress != null) {
                LinearProgressIndicator(
                    progress = { activeProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp),
                    strokeCap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
internal fun ScreenshotPreviewStripChip(
    shot: RecentScreenshot,
    hapticEnabled: Boolean,
    onPasteImage: () -> Unit,
    onPasteOcr: () -> Unit,
    onDismiss: () -> Unit
) {
    val kbColors = LocalTapwingKeyboardColors.current
    val context = LocalContext.current
    val view = LocalView.current
    val thumb by produceState<Bitmap?>(initialValue = null, shot.localImagePath, shot.uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                if (!shot.localImagePath.isNullOrBlank()) {
                    BitmapFactory.decodeFile(shot.localImagePath, opts)
                } else {
                    context.contentResolver.openInputStream(shot.uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
            }.getOrNull()
        }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = kbColors.stripChipSurface,
            modifier = Modifier.clickable {
                view.tapHaptic(hapticEnabled)
                onPasteImage()
            }
        ) {
            Row(
                modifier = Modifier.padding(start = 5.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val bmp = thumb
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Screenshot,
                        contentDescription = null,
                        tint = kbColors.keyText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.strip_paste_screenshot),
                    color = kbColors.stripChipText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = kbColors.cardAltSurface,
            modifier = Modifier.clickable {
                view.tapHaptic(hapticEnabled)
                onPasteOcr()
            }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = null,
                    tint = kbColors.keyText,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.strip_screenshot_ocr),
                    color = kbColors.keyText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Box(
            modifier = Modifier
                .sizeIn(minWidth = 36.dp, minHeight = 36.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) {
                    view.tapHaptic(hapticEnabled)
                    onDismiss()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.cd_close),
                tint = kbColors.keyHintText,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
