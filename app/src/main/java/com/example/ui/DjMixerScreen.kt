package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.audio.DeviceMusicBrowser
import com.example.audio.DjAudioEngine
import com.example.gdx.DjGdxFragment
import com.example.model.AudioSourceFormat
import com.example.model.DeckId
import com.example.model.DeckUiState
import com.example.model.FxTarget
import com.example.model.MixerUiState
import com.example.model.SamplerTarget
import com.example.ui.components.CrossfaderDock
import com.example.ui.components.DeckStageZone
import com.example.ui.components.FullIndependentWaveformChannel
import com.example.ui.components.HardwarePerformancePad
import com.example.ui.components.MasterBoosterTopBar
import com.example.ui.components.PlayPauseLedButton
import com.example.ui.components.RotaryEqKnob
import com.example.ui.components.StereoLedVuMeter
import com.example.ui.components.SyncWaveformMonitorTopBar
import com.example.ui.components.TopPhaseAndStemsSection
import com.example.ui.components.TrackCrateSheet
import com.example.ui.components.VerticalHardwareFader
import com.example.ui.theme.DeckACyan
import com.example.ui.theme.DeckBMagenta
import com.example.ui.theme.DeckSurface
import com.example.ui.theme.ElevatedControl
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LockBlue
import com.example.ui.theme.StudioChassis
import com.example.ui.theme.SyncGold
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VuGreen
import java.util.Locale
import kotlin.math.roundToInt

private class OpenAudioDocumentInDownloadsContract : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent {
        return super.createIntent(context, input).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(
                    DocumentsContract.EXTRA_INITIAL_URI,
                    DeviceMusicBrowser.createDownloadsInitialUri()
                )
            }
        }
    }
}

private class OpenDocumentTreeInDownloadsContract : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent {
        val initial = input ?: DeviceMusicBrowser.createDownloadsInitialUri()
        return super.createIntent(context, initial).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
        }
    }
}

@Composable
fun DjMixerScreen(
    viewModel: DjMixerViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val browserState by viewModel.folderBrowserState.collectAsStateWithLifecycle()
    var pendingPickerDeck by rememberSaveable { mutableStateOf<DeckId?>(null) }
    var permissionDeniedOnce by rememberSaveable { mutableStateOf(false) }
    var autoPromptedPermission by remember { mutableStateOf(false) }

    val openAudioLauncher = rememberLauncherForActivityResult(
        contract = OpenAudioDocumentInDownloadsContract()
    ) { uri ->
        val deck = pendingPickerDeck
        pendingPickerDeck = null
        if (uri != null && deck != null) {
            viewModel.loadAudioUri(deck, uri)
        }
    }

    val openTreeLauncher = rememberLauncherForActivityResult(
        contract = OpenDocumentTreeInDownloadsContract()
    ) { treeUri ->
        if (treeUri != null) {
            viewModel.onSafFolderLinked(treeUri)
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            permissionDeniedOnce = true
        }
        viewModel.onStoragePermissionResult(granted)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(StudioChassis)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // Adaptive vertical margins with edge-to-edge full horizontal width across all screen sizes
            val topOuterMargin = (maxHeight * 0.018f).coerceIn(4.dp, 14.dp)
            val sideInset = 2.dp
            val bottomInset = (maxHeight * 0.010f).coerceIn(3.dp, 10.dp)

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        start = sideInset,
                        end = sideInset,
                        top = topOuterMargin,
                        bottom = bottomInset
                    )
            ) {
                val waveformsSectionHeight = (maxHeight * 0.21f).coerceIn(60.dp, 108.dp)
                val sidePanelWidth = (maxWidth * 0.102f).coerceIn(62.dp, 106.dp)
                val stageAreaWidth = (maxWidth - 4.dp - sidePanelWidth * 2 - 10.dp).coerceAtLeast(240.dp)
                val centerMixerWidth = (stageAreaWidth * 0.42f).coerceIn(174.dp, 310.dp)
                val bottomPadHeight = (maxHeight * 0.108f).coerceIn(36.dp, 48.dp)

                SideEffect {
                    DjAudioEngine.centerMixerFraction = (centerMixerWidth / stageAreaWidth).coerceIn(0.28f, 0.48f)
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    // 0. TOP HEADER: A+ & Deck A stems/waveform | Centered Rhythm Visualizer + Shared FX | Deck B stems/waveform & B+
                    TopPhaseAndStemsSection(
                        deckA = state.deckA,
                        deckB = state.deckB,
                        onToggleStemMode = viewModel::toggleStemMode,
                        onToggleAiStemPart = viewModel::toggleAiStemPart,
                        onQuickPickDeckA = {
                            viewModel.openCrate(DeckId.A)
                        },
                        onQuickPickDeckB = {
                            viewModel.openCrate(DeckId.B)
                        },
                        isFxModeEnabled = state.isFxModeEnabled,
                        fxTarget = state.fxTarget,
                        onToggleFxMode = viewModel::toggleFxMode,
                        onSelectFxTarget = viewModel::setFxTarget,
                        isSamplerModeEnabled = state.isSamplerModeEnabled,
                        samplerTarget = state.samplerTarget,
                        onToggleSamplerMode = viewModel::toggleSamplerMode,
                        onSelectSamplerTarget = viewModel::setSamplerTarget,
                        onToggleTopWaveform = viewModel::toggleTopBarWaveform,
                        onSeekDeck = viewModel::seekDeck
                    )

                    // 1. TOP WAVEFORMS: TWO COMPLETE, INDEPENDENT, WIDE WAVEFORM CHANNELS + FIXED CENTER MARKER LINE
                    TopIndependentWideWaveformsSection(
                        state = state,
                        onTogglePlay = viewModel::togglePlay,
                        onSeekDeck = viewModel::seekDeck,
                        onLoadDeck = viewModel::openCrate,
                        onToggleLoop = viewModel::toggleLoop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(waveformsSectionHeight)
                    )

                    // 2. MIDDLE: Separated Full-Height Turntables with Center Mixer between them
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Outer Left: Deck A Tempo & Pitch
                        SideTempoPitchPanel(
                            deck = state.deckA,
                            accentColor = DeckACyan,
                            viewModel = viewModel,
                            modifier = Modifier
                                .width(sidePanelWidth)
                                .fillMaxHeight()
                        )

                        // Turntables Stage + Center Vertical Mixer right between the two platters
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                        ) {
                            GdxTurntableStage(modifier = Modifier.fillMaxSize())

                            val showFxA = state.isFxModeEnabled &&
                                (state.fxTarget == FxTarget.BOTH || state.fxTarget == FxTarget.DECK_A)
                            val showFxB = state.isFxModeEnabled &&
                                (state.fxTarget == FxTarget.BOTH || state.fxTarget == FxTarget.DECK_B)
                            val showSamplerA = state.isSamplerModeEnabled &&
                                (state.samplerTarget == SamplerTarget.BOTH || state.samplerTarget == SamplerTarget.DECK_A)
                            val showSamplerB = state.isSamplerModeEnabled &&
                                (state.samplerTarget == SamplerTarget.BOTH || state.samplerTarget == SamplerTarget.DECK_B)

                            Row(modifier = Modifier.fillMaxSize()) {
                                // Left Deck Zone (Platter/CUE/Loop tabs above platter + sliding panels + FX/Sampler)
                                DeckStageZone(
                                    deck = state.deckA,
                                    accentColor = DeckACyan,
                                    isLeftDeck = true,
                                    onSelectMode = { mode -> viewModel.setDeckPanelMode(DeckId.A, mode) },
                                    onTriggerOrSetHotCue = { idx -> viewModel.triggerOrSetHotCue(DeckId.A, idx) },
                                    onDeleteHotCue = { idx -> viewModel.clearHotCue(DeckId.A, idx) },
                                    onToggleBeatLoop = { beats -> viewModel.toggleBeatLoop(DeckId.A, beats) },
                                    showFxPanel = showFxA,
                                    onSetFxParam = { idx, value -> viewModel.setFxParam(DeckId.A, idx, value) },
                                    onResetFxParam = { idx -> viewModel.resetFxParam(DeckId.A, idx) },
                                    onResetAllFx = { viewModel.resetDeckFx(DeckId.A) },
                                    showSamplerPanel = showSamplerA,
                                    onTriggerSamplerPad = { padIdx -> viewModel.triggerSamplerPad(DeckId.A, padIdx) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )

                                // Center Vertical Mixer (EQ 1 | VOL 1 | VU | VOL 2 | EQ 2)
                                CenterVerticalMixerColumn(
                                    state = state,
                                    viewModel = viewModel,
                                    modifier = Modifier
                                        .width(centerMixerWidth)
                                        .fillMaxHeight()
                                )

                                // Right Deck Zone (Platter/CUE/Loop tabs above platter + sliding panels + FX/Sampler)
                                DeckStageZone(
                                    deck = state.deckB,
                                    accentColor = DeckBMagenta,
                                    isLeftDeck = false,
                                    onSelectMode = { mode -> viewModel.setDeckPanelMode(DeckId.B, mode) },
                                    onTriggerOrSetHotCue = { idx -> viewModel.triggerOrSetHotCue(DeckId.B, idx) },
                                    onDeleteHotCue = { idx -> viewModel.clearHotCue(DeckId.B, idx) },
                                    onToggleBeatLoop = { beats -> viewModel.toggleBeatLoop(DeckId.B, beats) },
                                    showFxPanel = showFxB,
                                    onSetFxParam = { idx, value -> viewModel.setFxParam(DeckId.B, idx, value) },
                                    onResetFxParam = { idx -> viewModel.resetFxParam(DeckId.B, idx) },
                                    onResetAllFx = { viewModel.resetDeckFx(DeckId.B) },
                                    showSamplerPanel = showSamplerB,
                                    onTriggerSamplerPad = { padIdx -> viewModel.triggerSamplerPad(DeckId.B, padIdx) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                )
                            }
                        }

                        // Outer Right: Deck B Tempo & Pitch
                        SideTempoPitchPanel(
                            deck = state.deckB,
                            accentColor = DeckBMagenta,
                            viewModel = viewModel,
                            modifier = Modifier
                                .width(sidePanelWidth)
                                .fillMaxHeight()
                        )
                    }

                    // 4. BOTTOM: Left [CUE | PLAY | SYNC] -- [CROSSFADER] -- Right [SYNC | PLAY | CUE]
                    BottomPerformanceCrossfaderDock(
                        state = state,
                        viewModel = viewModel,
                        padHeight = bottomPadHeight
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = state.errorMessage != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp)
        ) {
            state.errorMessage?.let { msg ->
                Snackbar(
                    containerColor = ElevatedControl,
                    contentColor = TextPrimary,
                    action = {
                        TextButton(onClick = viewModel::dismissError) {
                            Text("OK", color = DeckACyan)
                        }
                    }
                ) {
                    Text(msg)
                }
            }
        }

        val crateDeck = state.activeCrateDeck
        LaunchedEffect(crateDeck, browserState.hasStoragePermission) {
            if (crateDeck != null && !browserState.hasStoragePermission && !autoPromptedPermission) {
                autoPromptedPermission = true
                audioPermissionLauncher.launch(DeviceMusicBrowser.requiredAudioPermission())
            }
        }

        if (crateDeck != null) {
            TrackCrateSheet(
                targetDeck = crateDeck,
                presets = viewModel.builtInPresets,
                browserState = browserState,
                permissionDeniedOnce = permissionDeniedOnce,
                onNavigateFolder = viewModel::navigateToFolder,
                onNavigateUp = viewModel::navigateUpFolder,
                onRefreshFolders = { viewModel.refreshDeviceBrowser(preserveCurrentPath = true) },
                onRequestPermission = {
                    audioPermissionLauncher.launch(DeviceMusicBrowser.requiredAudioPermission())
                },
                onOpenAppSettings = {
                    val settingsIntent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    ).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(settingsIntent)
                },
                onPickDeviceFile = {
                    pendingPickerDeck = crateDeck
                    viewModel.closeCrate()
                    openAudioLauncher.launch(arrayOf("audio/*", "application/octet-stream"))
                },
                onLinkExternalFolder = {
                    openTreeLauncher.launch(DeviceMusicBrowser.createDownloadsInitialUri())
                },
                onSelectAudioFile = { audioFile ->
                    viewModel.loadAudioUri(crateDeck, audioFile.uri)
                },
                onSelectPreset = { preset ->
                    viewModel.loadBuiltInTrack(crateDeck, preset)
                },
                onDismiss = viewModel::closeCrate
            )
        }
    }
}

@Composable
private fun GdxTurntableStage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity

    AndroidView(
        modifier = modifier.testTag("libgdx_turntable_stage"),
        factory = { ctx ->
            FrameLayout(ctx).apply {
                id = R.id.gdx_stage_container
            }
        },
        update = { container ->
            val fm = activity?.supportFragmentManager ?: return@AndroidView
            if (fm.findFragmentByTag("DJ_GDX_STAGE") == null && !fm.isStateSaved) {
                fm.beginTransaction()
                    .replace(container.id, DjGdxFragment(), "DJ_GDX_STAGE")
                    .commitAllowingStateLoss()
            }
        }
    )
}

/**
 * Two full, independent, full-width waveform channels stacked vertically with a continuous
 * fixed center marker line, while keeping compact channel info & Loop/Load controls on the edges.
 */
@Composable
internal fun TopIndependentWideWaveformsSection(
    state: MixerUiState,
    onTogglePlay: (DeckId) -> Unit,
    onSeekDeck: (DeckId, Float) -> Unit,
    onLoadDeck: (DeckId) -> Unit,
    onToggleLoop: (DeckId) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            IndependentWideChannelRow(
                channelLabel = "CH 1",
                deck = state.deckA,
                accentColor = DeckACyan,
                contentDescriptionText = stringResource(R.string.cd_waveform_channel_a),
                onTogglePlay = onTogglePlay,
                onSeekDeck = onSeekDeck,
                onLoadDeck = onLoadDeck,
                onToggleLoop = onToggleLoop,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )

            IndependentWideChannelRow(
                channelLabel = "CH 2",
                deck = state.deckB,
                accentColor = DeckBMagenta,
                contentDescriptionText = stringResource(R.string.cd_waveform_channel_b),
                onTogglePlay = onTogglePlay,
                onSeekDeck = onSeekDeck,
                onLoadDeck = onLoadDeck,
                onToggleLoop = onToggleLoop,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            )
        }

        // Continuous fixed center marker line spanning across both wide independent channels
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width * 0.5f
            val triW = 5.dp.toPx()
            val triH = 5.dp.toPx()

            drawLine(
                color = Color.White.copy(alpha = 0.20f),
                start = Offset(cx, 0f),
                end = Offset(cx, size.height),
                strokeWidth = 5.dp.toPx()
            )
            drawLine(
                color = Color.White.copy(alpha = 0.96f),
                start = Offset(cx, 0f),
                end = Offset(cx, size.height),
                strokeWidth = 2.dp.toPx()
            )

            val topMarker = Path().apply {
                moveTo(cx - triW, 0f)
                lineTo(cx + triW, 0f)
                lineTo(cx, triH)
                close()
            }
            drawPath(path = topMarker, color = Color.White)

            val bottomMarker = Path().apply {
                moveTo(cx - triW, size.height)
                lineTo(cx + triW, size.height)
                lineTo(cx, size.height - triH)
                close()
            }
            drawPath(path = bottomMarker, color = Color.White)
        }
    }
}

@Composable
private fun IndependentWideChannelRow(
    channelLabel: String,
    deck: DeckUiState,
    accentColor: Color,
    contentDescriptionText: String,
    onTogglePlay: (DeckId) -> Unit,
    onSeekDeck: (DeckId, Float) -> Unit,
    onLoadDeck: (DeckId) -> Unit,
    onToggleLoop: (DeckId) -> Unit,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"

    Box(modifier = modifier) {
        // Full-width complete independent waveform
        FullIndependentWaveformChannel(
            deckId = deck.deckId,
            isPlaying = deck.isPlaying,
            accentColor = accentColor,
            contentDescriptionText = contentDescriptionText,
            onTogglePlay = onTogglePlay,
            onSeekDeck = onSeekDeck,
            onLongPressLoad = onLoadDeck,
            modifier = Modifier.fillMaxSize()
        )

        // Left floating compact channel badge (never obscures the center marker line)
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 5.dp, top = 3.dp)
                .widthIn(max = 196.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(StudioChassis.copy(alpha = 0.78f))
                .border(1.dp, HairlineBorder.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                .padding(horizontal = 4.dp, vertical = 1.5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ChannelTagPill(label = channelLabel, accentColor = accentColor)
            Text(
                text = deck.track?.title ?: stringResource(R.string.no_track_loaded),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 9.sp),
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Text(
                text = "${formatTime(deck.positionMs)}/${formatTime(deck.durationMs)}",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp),
                color = TextSecondary
            )
        }

        // Right floating Loop & Load controls
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 5.dp, top = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            LoopChipButton(
                isActive = deck.isLoopActive,
                onClick = { onToggleLoop(deck.deckId) },
                testTag = "loop_button_$suffix"
            )
            LoadChipButton(
                isLoading = deck.isLoading,
                accentColor = accentColor,
                onClick = { onLoadDeck(deck.deckId) },
                testTag = "load_button_$suffix"
            )
        }

        // Thin progress bar along bottom edge of channel
        LinearProgressIndicator(
            progress = { deck.progress },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 1.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(2.dp)),
            color = accentColor,
            trackColor = Color.Transparent
        )
    }
}

/**
 * Vertical Center Mixer placed directly between the two separated turntables:
 * Top strip: DJ Mixer Bar (Master Gain / Booster without saturation + Master VU)
 * Below: [EQ 1 Rotary Knobs] [VOL 1] [VU CH1|CH2] [VOL 2] [EQ 2 Rotary Knobs]
 */
@Composable
internal fun CenterVerticalMixerColumn(
    state: MixerUiState,
    viewModel: DjMixerViewModel,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                }
            }
        },
        color = DeckSurface,
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 3.dp, vertical = 2.dp)
        ) {
            val djBarH = (maxHeight * 0.19f).coerceIn(28.dp, 40.dp)
            val bodyH = (maxHeight - djBarH - 3.dp).coerceAtLeast(80.dp)
            val knobSize = ((bodyH - 42.dp) / 3f).coerceIn(18.dp, 34.dp)
            val faderW = (maxWidth * 0.125f).coerceIn(22.dp, 32.dp)

            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Temporarily replace DJ Mixer bar with beat-sync waveform monitor when an MP3 track is loaded;
                // keep DJ Mixer controls fixed for WAV and built-in tracks.
                val hasMp3Loaded = state.deckA.track?.sourceFormat == AudioSourceFormat.MP3 ||
                    state.deckB.track?.sourceFormat == AudioSourceFormat.MP3
                if (hasMp3Loaded) {
                    SyncWaveformMonitorTopBar(
                        deckA = state.deckA,
                        deckB = state.deckB,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(djBarH)
                    )
                } else {
                    MasterBoosterTopBar(
                        masterGain = state.masterVolume,
                        isLimiterEngaged = state.isLimiterEngaged,
                        vuLeft = state.masterVuLeft,
                        vuRight = state.masterVuRight,
                        onGainChange = viewModel::setMasterVolume,
                        onResetUnity = viewModel::resetMasterVolume,
                        compactColumnMode = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(djBarH)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Channel 1 Vertical 3-Band EQ Rotary Knobs + Mute Buttons beside VOL 1
                    VerticalEqStack(
                        deck = state.deckA,
                        accentColor = DeckACyan,
                        knobSize = knobSize,
                        viewModel = viewModel,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    // Center Cluster: VOL 1 + Dual Channel VU Meters + VOL 2 right in the middle
                    Row(
                        modifier = Modifier.fillMaxHeight(),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        VerticalHardwareFader(
                            label = "VOL 1",
                            valueText = "${(state.deckA.volume * 100).roundToInt()}%",
                            normalizedValue = state.deckA.volume,
                            accentColor = DeckACyan,
                            hasCenterDetent = false,
                            fillFaderHeight = true,
                            onNormalizedChange = { viewModel.setVolume(DeckId.A, it) },
                            onReset = { viewModel.setVolume(DeckId.A, 0.85f) },
                            testTag = "volume_fader_a",
                            faderWidth = faderW,
                            modifier = Modifier.fillMaxHeight()
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            StereoLedVuMeter(
                                leftLevel = state.deckA.vuLevel,
                                rightLevel = state.deckA.vuLevel * 0.95f,
                                segments = 10,
                                modifier = Modifier
                                    .width(8.dp)
                                    .fillMaxHeight()
                            )
                            StereoLedVuMeter(
                                leftLevel = state.deckB.vuLevel,
                                rightLevel = state.deckB.vuLevel * 0.95f,
                                segments = 10,
                                modifier = Modifier
                                    .width(8.dp)
                                    .fillMaxHeight()
                            )
                        }

                        VerticalHardwareFader(
                            label = "VOL 2",
                            valueText = "${(state.deckB.volume * 100).roundToInt()}%",
                            normalizedValue = state.deckB.volume,
                            accentColor = DeckBMagenta,
                            hasCenterDetent = false,
                            fillFaderHeight = true,
                            onNormalizedChange = { viewModel.setVolume(DeckId.B, it) },
                            onReset = { viewModel.setVolume(DeckId.B, 0.85f) },
                            testTag = "volume_fader_b",
                            faderWidth = faderW,
                            modifier = Modifier.fillMaxHeight()
                        )
                    }

                    // Channel 2 Vertical 3-Band EQ Rotary Knobs + Mute Buttons beside VOL 2
                    VerticalEqStack(
                        deck = state.deckB,
                        accentColor = DeckBMagenta,
                        knobSize = knobSize,
                        viewModel = viewModel,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
            }
        }
    }
}

@Composable
private fun VerticalEqStack(
    deck: DeckUiState,
    accentColor: Color,
    knobSize: Dp,
    viewModel: DjMixerViewModel,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    Column(
        modifier = modifier.padding(horizontal = 1.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        RotaryEqKnob(
            label = stringResource(R.string.label_eq_high),
            valueDb = deck.eq.highDb,
            isKilled = deck.eq.highKill,
            isBypassed = deck.eq.highBypass,
            accentColor = accentColor,
            onValueChange = { viewModel.setEqBand(deck.deckId, EqBand.HIGH, it) },
            onToggleKill = { viewModel.toggleEqKill(deck.deckId, EqBand.HIGH) },
            onToggleBypass = { viewModel.toggleEqBypass(deck.deckId, EqBand.HIGH) },
            onReset = { viewModel.setEqBand(deck.deckId, EqBand.HIGH, 0f) },
            testTag = "eq_high_$suffix",
            knobSize = knobSize,
            compact = true,
            expandToFill = true,
            modifier = Modifier.weight(1f)
        )
        RotaryEqKnob(
            label = stringResource(R.string.label_eq_mid),
            valueDb = deck.eq.midDb,
            isKilled = deck.eq.midKill,
            isBypassed = deck.eq.midBypass,
            accentColor = accentColor,
            onValueChange = { viewModel.setEqBand(deck.deckId, EqBand.MID, it) },
            onToggleKill = { viewModel.toggleEqKill(deck.deckId, EqBand.MID) },
            onToggleBypass = { viewModel.toggleEqBypass(deck.deckId, EqBand.MID) },
            onReset = { viewModel.setEqBand(deck.deckId, EqBand.MID, 0f) },
            testTag = "eq_mid_$suffix",
            knobSize = knobSize,
            compact = true,
            expandToFill = true,
            modifier = Modifier.weight(1f)
        )
        RotaryEqKnob(
            label = stringResource(R.string.label_eq_low),
            valueDb = deck.eq.lowDb,
            isKilled = deck.eq.lowKill,
            isBypassed = deck.eq.lowBypass,
            accentColor = accentColor,
            onValueChange = { viewModel.setEqBand(deck.deckId, EqBand.LOW, it) },
            onToggleKill = { viewModel.toggleEqKill(deck.deckId, EqBand.LOW) },
            onToggleBypass = { viewModel.toggleEqBypass(deck.deckId, EqBand.LOW) },
            onReset = { viewModel.setEqBand(deck.deckId, EqBand.LOW, 0f) },
            testTag = "eq_low_$suffix",
            knobSize = knobSize,
            compact = true,
            expandToFill = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ChannelTagPill(
    label: String,
    accentColor: Color
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(accentColor.copy(alpha = 0.2f))
            .border(1.dp, accentColor.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
            color = accentColor
        )
    }
}

@Composable
private fun SideTempoPitchPanel(
    deck: DeckUiState,
    accentColor: Color,
    viewModel: DjMixerViewModel,
    modifier: Modifier = Modifier
) {
    SideTempoPitchContent(
        deck = deck,
        accentColor = accentColor,
        onTempoChange = { viewModel.setTempo(deck.deckId, it) },
        onResetTempo = { viewModel.resetTempo(deck.deckId) },
        onPitchChange = { viewModel.setPitch(deck.deckId, it) },
        onResetPitch = { viewModel.resetPitch(deck.deckId) },
        onToggleTempoLock = { viewModel.toggleTempoLock(deck.deckId) },
        onTogglePitchLock = { viewModel.togglePitchLock(deck.deckId) },
        modifier = modifier
    )
}

@Composable
internal fun SideTempoPitchContent(
    deck: DeckUiState,
    accentColor: Color,
    onTempoChange: (Float) -> Unit,
    onResetTempo: () -> Unit,
    onPitchChange: (Float) -> Unit,
    onResetPitch: () -> Unit,
    onToggleTempoLock: () -> Unit,
    onTogglePitchLock: () -> Unit,
    modifier: Modifier = Modifier
) {
    val suffix = if (deck.deckId == DeckId.A) "a" else "b"
    val tempoNorm = ((deck.tempoPercent + 25f) / 50f).coerceIn(0f, 1f)
    val pitchNorm = ((deck.pitchSemitones + 12f) / 24f).coerceIn(0f, 1f)
    val lockBlinkTransition = rememberInfiniteTransition(label = "tempo_pitch_lock_$suffix")
    val lockBlinkAlpha by lockBlinkTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 420, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "lock_blink_alpha_$suffix"
    )

    Surface(
        modifier = modifier,
        color = DeckSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 3.dp, vertical = 2.dp)
        ) {
            val faderW = (maxWidth * 0.46f).coerceIn(25.dp, 36.dp)
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VerticalHardwareFader(
                        label = "TEMPO",
                        valueText = String.format(Locale.US, "%+.0f%%", deck.tempoPercent),
                        normalizedValue = tempoNorm,
                        accentColor = accentColor,
                        hasCenterDetent = true,
                        isLocked = deck.isTempoLocked,
                        lockBlinkAlpha = lockBlinkAlpha,
                        fillFaderHeight = true,
                        onNormalizedChange = { norm ->
                            onTempoChange((norm * 50f) - 25f)
                        },
                        onReset = onResetTempo,
                        testTag = "tempo_fader_$suffix",
                        faderWidth = faderW,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    VerticalHardwareFader(
                        label = "PITCH",
                        valueText = String.format(Locale.US, "%+.0fst", deck.pitchSemitones),
                        normalizedValue = pitchNorm,
                        accentColor = accentColor,
                        hasCenterDetent = true,
                        isLocked = deck.isPitchLocked,
                        lockBlinkAlpha = lockBlinkAlpha,
                        fillFaderHeight = true,
                        onNormalizedChange = { norm ->
                            onPitchChange((norm * 24f) - 12f)
                        },
                        onReset = onResetPitch,
                        testTag = "pitch_fader_$suffix",
                        faderWidth = faderW,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LockToggleButton(
                        isLocked = deck.isTempoLocked,
                        blinkAlpha = lockBlinkAlpha,
                        contentDescription = stringResource(R.string.cd_lock_tempo),
                        testTag = "tempo_lock_$suffix",
                        onClick = onToggleTempoLock,
                        modifier = Modifier.weight(1f)
                    )

                    LockToggleButton(
                        isLocked = deck.isPitchLocked,
                        blinkAlpha = lockBlinkAlpha,
                        contentDescription = stringResource(R.string.cd_lock_pitch),
                        testTag = "pitch_lock_$suffix",
                        onClick = onTogglePitchLock,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun LockToggleButton(
    isLocked: Boolean,
    blinkAlpha: Float,
    contentDescription: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 26.dp)
            .clip(RoundedCornerShape(6.dp))
            .drawBehind {
                val radius = 6.dp.toPx()
                val bgColor = if (isLocked) {
                    LockBlue.copy(alpha = 0.28f * blinkAlpha + 0.08f)
                } else {
                    ElevatedControl
                }
                val borderColor = if (isLocked) {
                    LockBlue.copy(alpha = blinkAlpha)
                } else {
                    HairlineBorder
                }
                drawRoundRect(
                    color = bgColor,
                    cornerRadius = CornerRadius(radius, radius)
                )
                drawRoundRect(
                    color = borderColor,
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(width = 1.dp.toPx())
                )
            }
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
            contentDescription = contentDescription,
            tint = if (isLocked) {
                LockBlue.copy(alpha = blinkAlpha.coerceAtLeast(0.55f))
            } else {
                TextSecondary
            },
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun LoadChipButton(
    isLoading: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(ElevatedControl.copy(alpha = 0.9f))
            .border(1.dp, accentColor.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
            .clickable { onClick() }
            .testTag(testTag)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(10.dp),
                color = accentColor,
                strokeWidth = 1.5.dp
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = stringResource(R.string.cd_load_track),
                    tint = accentColor,
                    modifier = Modifier.size(10.dp)
                )
                Text(
                    text = stringResource(R.string.action_load),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 7.5.sp),
                    color = TextPrimary
                )
            }
        }
    }
}

@Composable
private fun LoopChipButton(
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (isActive) VuGreen.copy(alpha = 0.26f) else ElevatedControl.copy(alpha = 0.9f))
            .border(
                1.dp,
                if (isActive) VuGreen else HairlineBorder,
                RoundedCornerShape(5.dp)
            )
            .clickable { onClick() }
            .testTag(testTag)
            .padding(horizontal = 4.dp, vertical = 1.5.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Loop,
            contentDescription = stringResource(R.string.cd_loop),
            tint = if (isActive) VuGreen else TextSecondary,
            modifier = Modifier.size(10.dp)
        )
    }
}

/**
 * Bottom Horizontal Hardware Bar (Mirrored symmetrically outward from Crossfader):
 * Left (Deck A): [CUE] -> [PLAY] -> [SYNC]
 * Center: [CROSSFADER]
 * Right (Deck B): [SYNC] -> [PLAY] -> [CUE]
 */
@Composable
internal fun BottomPerformanceCrossfaderDock(
    state: MixerUiState,
    viewModel: DjMixerViewModel,
    padHeight: Dp = 39.dp
) {
    val syncBpmA = state.deckA.track?.let { formatExactBpm(state.deckA.effectiveBpm) }
    val syncBpmB = state.deckB.track?.let { formatExactBpm(state.deckB.effectiveBpm) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        // Left Side (Deck A): CUE -> PLAY -> SYNC (SYNC adjacent to Crossfader)
        Row(
            modifier = Modifier.weight(0.32f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HardwarePerformancePad(
                label = "CUE",
                accentColor = SyncGold,
                contentDescriptionText = stringResource(R.string.cd_cue),
                onClick = { viewModel.triggerCue(DeckId.A) },
                testTag = "cue_button_a",
                compactMode = true,
                padHeight = padHeight,
                modifier = Modifier.weight(1f)
            )
            PlayPauseLedButton(
                isPlaying = state.deckA.isPlaying,
                hasTrack = state.deckA.track != null,
                accentColor = DeckACyan,
                onClick = { viewModel.togglePlay(DeckId.A) },
                testTag = "play_button_a",
                compactMode = true,
                padHeight = padHeight,
                modifier = Modifier.weight(1.12f)
            )
            HardwarePerformancePad(
                label = "SYNC",
                subLabel = syncBpmA,
                isActive = state.deckA.isSyncActive,
                accentColor = DeckACyan,
                contentDescriptionText = stringResource(R.string.cd_sync),
                onClick = { viewModel.syncBpm(DeckId.A) },
                testTag = "sync_button_a",
                compactMode = true,
                padHeight = padHeight,
                modifier = Modifier.weight(1.05f)
            )
        }

        // Center: Crossfader
        CrossfaderDock(
            crossfader = state.crossfader,
            curve = state.crossfaderCurve,
            onCrossfaderChange = viewModel::setCrossfader,
            onResetCenter = { viewModel.setCrossfader(0f) },
            onToggleCurve = viewModel::toggleCrossfaderCurve,
            compactMode = true,
            isDeckAPlaying = state.deckA.isPlaying,
            isDeckBPlaying = state.deckB.isPlaying,
            deckAVolume = state.deckA.volume,
            deckBVolume = state.deckB.volume,
            deckAVu = state.deckA.vuLevel,
            deckBVu = state.deckB.vuLevel,
            modifier = Modifier.weight(0.36f)
        )

        // Right Side (Deck B): SYNC -> PLAY -> CUE (SYNC adjacent to Crossfader)
        Row(
            modifier = Modifier.weight(0.32f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HardwarePerformancePad(
                label = "SYNC",
                subLabel = syncBpmB,
                isActive = state.deckB.isSyncActive,
                accentColor = DeckBMagenta,
                contentDescriptionText = stringResource(R.string.cd_sync),
                onClick = { viewModel.syncBpm(DeckId.B) },
                testTag = "sync_button_b",
                compactMode = true,
                padHeight = padHeight,
                modifier = Modifier.weight(1.05f)
            )
            PlayPauseLedButton(
                isPlaying = state.deckB.isPlaying,
                hasTrack = state.deckB.track != null,
                accentColor = DeckBMagenta,
                onClick = { viewModel.togglePlay(DeckId.B) },
                testTag = "play_button_b",
                compactMode = true,
                padHeight = padHeight,
                modifier = Modifier.weight(1.12f)
            )
            HardwarePerformancePad(
                label = "CUE",
                accentColor = SyncGold,
                contentDescriptionText = stringResource(R.string.cd_cue),
                onClick = { viewModel.triggerCue(DeckId.B) },
                testTag = "cue_button_b",
                compactMode = true,
                padHeight = padHeight,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

internal fun formatExactBpm(bpm: Float): String {
    return String.format(Locale.US, "%.1f BPM", bpm)
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
