package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioTrackDecoder
import com.example.audio.BuiltInTrackGenerator
import com.example.audio.DeviceAudioIndex
import com.example.audio.DeviceMusicBrowser
import com.example.audio.DjAudioEngine
import com.example.audio.FolderBrowserSnapshot
import com.example.model.AiStemType
import com.example.model.BuiltInTrackPreset
import com.example.model.CrossfaderCurve
import com.example.model.DeckFxState
import com.example.model.DeckId
import com.example.model.DeckPanelMode
import com.example.model.EqState
import com.example.model.FxTarget
import com.example.model.MixerUiState
import com.example.model.SamplerTarget
import com.example.model.StemIsolationMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EqBand { HIGH, MID, LOW }

class DjMixerViewModel(application: Application) : AndroidViewModel(application) {
    private val engine = DjAudioEngine

    private var activeCrateDeck: DeckId? = null
    private var errorMessage: String? = null
    private var panelModeA: DeckPanelMode = DeckPanelMode.PLATTER
    private var panelModeB: DeckPanelMode = DeckPanelMode.PLATTER
    private var topWaveformVisibleA: Boolean = false
    private var topWaveformVisibleB: Boolean = false

    private val _uiState = MutableStateFlow(engine.snapshotUiState())
    val uiState: StateFlow<MixerUiState> = _uiState.asStateFlow()

    private var cachedAudioIndex = DeviceAudioIndex()
    private var currentBrowserPath: String? = null
    private val _folderBrowserState = MutableStateFlow(
        FolderBrowserSnapshot(
            hasStoragePermission = DeviceMusicBrowser.hasAudioPermission(application)
        )
    )
    val folderBrowserState: StateFlow<FolderBrowserSnapshot> = _folderBrowserState.asStateFlow()

    val builtInPresets: List<BuiltInTrackPreset> = BuiltInTrackGenerator.presets

    init {
        engine.startEngine()
        engine.initLocalStemEngine(getApplication())
        preloadDefaultDecks()
        startTelemetryLoop()
    }

    private fun preloadDefaultDecks() {
        viewModelScope.launch(Dispatchers.Default) {
            if (engine.deckA.metadata == null) {
                engine.deckA.isLoading = true
                val dataA = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[0])
                engine.deckA.loadTrack(dataA)
            }
            if (engine.deckB.metadata == null) {
                engine.deckB.isLoading = true
                val dataB = BuiltInTrackGenerator.generate(BuiltInTrackGenerator.presets[1])
                engine.deckB.loadTrack(dataB)
            }
            emitSnapshot()
        }
    }

    private fun startTelemetryLoop() {
        viewModelScope.launch {
            while (isActive) {
                emitSnapshot()
                delay(33L) // ~30 Hz UI telemetry
            }
        }
    }

    private fun emitSnapshot() {
        _uiState.value = engine.snapshotUiState(
            activeCrateDeck = activeCrateDeck,
            errorMessage = errorMessage,
            panelModeA = panelModeA,
            panelModeB = panelModeB,
            topWaveformVisibleA = topWaveformVisibleA,
            topWaveformVisibleB = topWaveformVisibleB
        )
    }

    fun toggleTopBarWaveform(deckId: DeckId) {
        if (deckId == DeckId.A) {
            topWaveformVisibleA = !topWaveformVisibleA
        } else {
            topWaveformVisibleB = !topWaveformVisibleB
        }
        emitSnapshot()
    }

    fun setDeckPanelMode(deckId: DeckId, mode: DeckPanelMode) {
        if (deckId == DeckId.A) {
            panelModeA = mode
        } else {
            panelModeB = mode
        }
        // If user directly switches Platter/CUE/Loop on a deck that is currently showing FX or Sampler,
        // exit FX/Sampler for that deck alone while keeping the other deck's view intact.
        if (engine.isFxModeEnabled) {
            when (engine.fxTarget) {
                FxTarget.BOTH -> {
                    engine.setFxTargetMode(if (deckId == DeckId.A) FxTarget.DECK_B else FxTarget.DECK_A)
                }
                FxTarget.DECK_A -> if (deckId == DeckId.A) engine.setFxModeEnabled(false)
                FxTarget.DECK_B -> if (deckId == DeckId.B) engine.setFxModeEnabled(false)
            }
        }
        if (engine.isSamplerModeEnabled) {
            when (engine.samplerTarget) {
                SamplerTarget.BOTH -> {
                    engine.setSamplerTargetMode(if (deckId == DeckId.A) SamplerTarget.DECK_B else SamplerTarget.DECK_A)
                }
                SamplerTarget.DECK_A -> if (deckId == DeckId.A) engine.setSamplerModeEnabled(false)
                SamplerTarget.DECK_B -> if (deckId == DeckId.B) engine.setSamplerModeEnabled(false)
            }
        }
        emitSnapshot()
    }

    fun toggleFxMode() {
        engine.toggleFxMode()
        emitSnapshot()
    }

    fun setFxTarget(target: FxTarget) {
        engine.activateFxTarget(target)
        emitSnapshot()
    }

    fun toggleSamplerMode() {
        engine.toggleSamplerMode()
        emitSnapshot()
    }

    fun setSamplerTarget(target: SamplerTarget) {
        engine.activateSamplerTarget(target)
        emitSnapshot()
    }

    fun triggerSamplerPad(deckId: DeckId, padIndex: Int) {
        engine.triggerSamplerPad(deckId, padIndex)
        emitSnapshot()
    }

    fun setFxParam(deckId: DeckId, index: Int, value: Float) {
        engine.deck(deckId).setFxParam(index, value)
        emitSnapshot()
    }

    fun resetFxParam(deckId: DeckId, index: Int) {
        engine.deck(deckId).setFxParam(index, DeckFxState.defaultAt(index))
        emitSnapshot()
    }

    fun resetDeckFx(deckId: DeckId) {
        engine.deck(deckId).resetFx()
        emitSnapshot()
    }

    fun togglePlay(deckId: DeckId) {
        engine.togglePlay(deckId)
        emitSnapshot()
    }

    fun triggerCue(deckId: DeckId) {
        engine.deck(deckId).triggerCue()
        emitSnapshot()
    }

    fun triggerOrSetHotCue(deckId: DeckId, slotIndex: Int) {
        engine.deck(deckId).triggerOrSetHotCue(slotIndex)
        emitSnapshot()
    }

    fun clearHotCue(deckId: DeckId, slotIndex: Int) {
        engine.deck(deckId).clearHotCue(slotIndex)
        emitSnapshot()
    }

    fun syncBpm(deckId: DeckId) {
        engine.syncDeck(deckId)
        emitSnapshot()
    }

    fun toggleLoop(deckId: DeckId) {
        engine.deck(deckId).toggleLoop()
        emitSnapshot()
    }

    fun toggleBeatLoop(deckId: DeckId, beats: Float) {
        engine.deck(deckId).toggleBeatLoop(beats)
        emitSnapshot()
    }

    fun seekDeck(deckId: DeckId, progress: Float) {
        engine.deck(deckId).seekNormalized(progress)
        emitSnapshot()
    }

    fun setTempo(deckId: DeckId, tempoPercent: Float) {
        engine.deck(deckId).updateTempo(tempoPercent)
        emitSnapshot()
    }

    fun resetTempo(deckId: DeckId) {
        engine.deck(deckId).updateTempo(0f)
        emitSnapshot()
    }

    fun setPitch(deckId: DeckId, semitones: Float) {
        engine.deck(deckId).updatePitch(semitones)
        emitSnapshot()
    }

    fun resetPitch(deckId: DeckId) {
        engine.deck(deckId).updatePitch(0f)
        emitSnapshot()
    }

    fun toggleTempoLock(deckId: DeckId) {
        engine.deck(deckId).toggleTempoLock()
        emitSnapshot()
    }

    fun togglePitchLock(deckId: DeckId) {
        engine.deck(deckId).togglePitchLock()
        emitSnapshot()
    }

    fun toggleKeyLock(deckId: DeckId) {
        val deck = engine.deck(deckId)
        deck.updateKeyLock(!deck.keyLock)
        emitSnapshot()
    }

    fun setVolume(deckId: DeckId, volume: Float) {
        engine.deck(deckId).updateVolume(volume)
        emitSnapshot()
    }

    fun setEqBand(deckId: DeckId, band: EqBand, gainDb: Float) {
        val deck = engine.deck(deckId)
        val cur = deck.eqState
        val next = when (band) {
            EqBand.HIGH -> if (cur.highBypass || cur.highKill) cur else cur.copy(highDb = gainDb.coerceIn(-24f, 12f))
            EqBand.MID -> if (cur.midBypass || cur.midKill) cur else cur.copy(midDb = gainDb.coerceIn(-24f, 12f))
            EqBand.LOW -> if (cur.lowBypass || cur.lowKill) cur else cur.copy(lowDb = gainDb.coerceIn(-24f, 12f))
        }
        if (next != cur) {
            deck.updateEq(next)
            emitSnapshot()
        }
    }

    fun toggleEqKill(deckId: DeckId, band: EqBand) {
        val deck = engine.deck(deckId)
        val cur = deck.eqState
        val next = when (band) {
            EqBand.HIGH -> if (cur.highKill) {
                cur.copy(highKill = false, highBypass = false)
            } else {
                cur.copy(highKill = true)
            }
            EqBand.MID -> if (cur.midKill) {
                cur.copy(midKill = false, midBypass = false)
            } else {
                cur.copy(midKill = true)
            }
            EqBand.LOW -> if (cur.lowKill) {
                cur.copy(lowKill = false, lowBypass = false)
            } else {
                cur.copy(lowKill = true)
            }
        }
        deck.updateEq(next)
        emitSnapshot()
    }

    fun toggleEqBypass(deckId: DeckId, band: EqBand) {
        val deck = engine.deck(deckId)
        val cur = deck.eqState
        val next = when (band) {
            EqBand.HIGH -> if (cur.highKill) {
                cur.copy(highKill = false, highBypass = false)
            } else {
                cur.copy(highBypass = !cur.highBypass)
            }
            EqBand.MID -> if (cur.midKill) {
                cur.copy(midKill = false, midBypass = false)
            } else {
                cur.copy(midBypass = !cur.midBypass)
            }
            EqBand.LOW -> if (cur.lowKill) {
                cur.copy(lowKill = false, lowBypass = false)
            } else {
                cur.copy(lowBypass = !cur.lowBypass)
            }
        }
        deck.updateEq(next)
        emitSnapshot()
    }

    fun resetEq(deckId: DeckId) {
        engine.deck(deckId).updateEq(EqState())
        emitSnapshot()
    }

    fun setCrossfader(value: Float) {
        engine.crossfader = value.coerceIn(-1f, 1f)
        emitSnapshot()
    }

    fun toggleCrossfaderCurve() {
        engine.crossfaderCurve = when (engine.crossfaderCurve) {
            CrossfaderCurve.SMOOTH -> CrossfaderCurve.SHARP
            CrossfaderCurve.SHARP -> CrossfaderCurve.SMOOTH
        }
        emitSnapshot()
    }

    fun setMasterVolume(value: Float) {
        engine.masterVolume = value.coerceIn(0f, DjAudioEngine.MAX_MASTER_BOOST)
        emitSnapshot()
    }

    fun resetMasterVolume() {
        engine.masterVolume = 1.0f
        emitSnapshot()
    }

    fun toggleStemMode(deckId: DeckId, mode: StemIsolationMode) {
        engine.toggleStemMode(deckId, mode)
        emitSnapshot()
    }

    fun toggleAiStemPart(deckId: DeckId, part: AiStemType) {
        engine.toggleAiStemPart(deckId, part)
        emitSnapshot()
    }

    fun openCrate(deckId: DeckId) {
        activeCrateDeck = deckId
        emitSnapshot()
        refreshDeviceBrowser(preserveCurrentPath = true)
    }

    fun closeCrate() {
        activeCrateDeck = null
        emitSnapshot()
    }

    fun refreshDeviceBrowser(preserveCurrentPath: Boolean = true) {
        val app = getApplication<Application>()
        val hasPerm = DeviceMusicBrowser.hasAudioPermission(app)
        val linkedCount = DeviceMusicBrowser.getLinkedSafTreeUris(app).size
        _folderBrowserState.value = _folderBrowserState.value.copy(
            hasStoragePermission = hasPerm,
            isScanning = true,
            linkedFolderCount = linkedCount,
            scanError = null
        )

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val index = DeviceMusicBrowser.scanDeviceStorage(app)
                cachedAudioIndex = index
                val targetPath = if (preserveCurrentPath && currentBrowserPath != null) {
                    currentBrowserPath!!
                } else {
                    DeviceMusicBrowser.defaultStartPath(index)
                }
                val snapshot = DeviceMusicBrowser.buildSnapshot(
                    index = index,
                    requestedPath = targetPath,
                    hasStoragePermission = hasPerm,
                    isScanning = false,
                    linkedFolderCount = linkedCount
                )
                currentBrowserPath = snapshot.currentPath
                _folderBrowserState.value = snapshot
            } catch (e: Exception) {
                _folderBrowserState.value = _folderBrowserState.value.copy(
                    hasStoragePermission = hasPerm,
                    isScanning = false,
                    scanError = e.localizedMessage ?: "No se pudieron leer las carpetas del almacenamiento."
                )
            }
        }
    }

    fun navigateToFolder(relativePath: String) {
        val app = getApplication<Application>()
        val hasPerm = DeviceMusicBrowser.hasAudioPermission(app)
        val linkedCount = DeviceMusicBrowser.getLinkedSafTreeUris(app).size
        val snapshot = DeviceMusicBrowser.buildSnapshot(
            index = cachedAudioIndex,
            requestedPath = relativePath,
            hasStoragePermission = hasPerm,
            isScanning = false,
            linkedFolderCount = linkedCount
        )
        currentBrowserPath = snapshot.currentPath
        _folderBrowserState.value = snapshot
    }

    fun navigateUpFolder(): Boolean {
        val current = _folderBrowserState.value.currentPath
        if (current.isEmpty()) return false
        navigateToFolder(DeviceMusicBrowser.parentPath(current))
        return true
    }

    fun onStoragePermissionResult(granted: Boolean) {
        refreshDeviceBrowser(preserveCurrentPath = granted)
    }

    fun onSafFolderLinked(treeUri: Uri) {
        val app = getApplication<Application>()
        DeviceMusicBrowser.persistSafTreeUri(app, treeUri)
        refreshDeviceBrowser(preserveCurrentPath = false)
    }

    fun dismissError() {
        errorMessage = null
        emitSnapshot()
    }

    fun loadBuiltInTrack(deckId: DeckId, preset: BuiltInTrackPreset) {
        activeCrateDeck = null
        val deck = engine.deck(deckId)
        deck.isLoading = true
        emitSnapshot()

        viewModelScope.launch(Dispatchers.Default) {
            try {
                val data = BuiltInTrackGenerator.generate(preset)
                deck.loadTrack(data)
            } catch (e: Exception) {
                deck.isLoading = false
                errorMessage = e.localizedMessage ?: "Error al generar pista"
            }
            emitSnapshot()
        }
    }

    fun loadAudioUri(deckId: DeckId, uri: Uri) {
        activeCrateDeck = null
        errorMessage = null
        val deck = engine.deck(deckId)
        deck.isLoading = true
        emitSnapshot()

        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                if (uri.scheme == "content") {
                    try {
                        app.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {}
                }
                val data = AudioTrackDecoder.decodeFromUri(app, uri)
                withContext(Dispatchers.Default) {
                    deck.loadTrack(data)
                }
            } catch (e: Exception) {
                deck.isLoading = false
                errorMessage = e.localizedMessage
                    ?: "No se pudo abrir o reproducir el archivo de audio seleccionado."
            }
            emitSnapshot()
        }
    }

    override fun onCleared() {
        super.onCleared()
        engine.stopEngine()
    }
}
