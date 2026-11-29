package com.wavecue.app.ui.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wavecue.app.export.ExportManager
import com.wavecue.app.playback.PlaybackController
import com.wavecue.core.analysis.SilenceDetector
import com.wavecue.core.analysis.WaveformData
import com.wavecue.core.data.db.TrackEntity
import com.wavecue.core.data.repo.AnalysisRepository
import com.wavecue.core.data.repo.AnnotationRepository
import com.wavecue.core.data.repo.LibraryRepository
import com.wavecue.core.data.repo.SettingsRepository
import com.wavecue.core.model.AppSettings
import com.wavecue.core.model.FlagItem
import com.wavecue.core.model.NoteItem
import com.wavecue.core.model.SegmentPlayback
import com.wavecue.core.model.SilenceRegion
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val controller: PlaybackController,
    private val library: LibraryRepository,
    private val annotations: AnnotationRepository,
    private val analysis: AnalysisRepository,
    settings: SettingsRepository,
    private val exportManager: ExportManager,
) : ViewModel() {

    val state = controller.state
    val positionMs = controller.positionMs
    val media = controller.media
    val current = controller.current
    val queue = controller.queue
    val queueIndex = controller.queueIndex
    val queueLabel = controller.queueLabel
    val diagnostics = controller.diagnostics

    companion object {
        private const val LABEL_SHUFFLED = "Slices shuffled"
        private const val LABEL_ORDERED = "Slices ordered"
    }

    private val _track = MutableStateFlow<TrackEntity?>(null)
    val track: StateFlow<TrackEntity?> = _track

    private val _waveform = MutableStateFlow<WaveformData?>(null)
    val waveform: StateFlow<WaveformData?> = _waveform

    private val _progress = MutableStateFlow<Float?>(null)
    val progress: StateFlow<Float?> = _progress

    private val _pendingSilence = MutableStateFlow<List<SilenceRegion>>(emptyList())
    val pendingSilence: StateFlow<List<SilenceRegion>> = _pendingSilence

    private val _detecting = MutableStateFlow(false)
    val detecting: StateFlow<Boolean> = _detecting

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    val settings: StateFlow<AppSettings> = settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val flags: StateFlow<List<FlagItem>> = current
        .flatMapLatest { item ->
            if (item == null) flowOf(emptyList()) else annotations.flags(item.trackId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val notes: StateFlow<List<NoteItem>> = current
        .flatMapLatest { item ->
            if (item == null) flowOf(emptyList()) else annotations.notes(item.trackId)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** True while the active queue is a shuffled slices queue. */
    val segmentsShuffled: StateFlow<Boolean> = queueLabel
        .map { it == LABEL_SHUFFLED }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * Flags in the order they appear in the active slices queue. When no
     * slices queue is active, the natural chronological order is used.
     */
    val orderedFlags: StateFlow<List<FlagItem>> =
        combine(flags, queue, queueLabel) { flags, queue, label ->
            if (label == LABEL_SHUFFLED || label == LABEL_ORDERED) {
                val remaining = flags.associateBy { it.timeMs }.toMutableMap()
                val ordered = mutableListOf<FlagItem>()
                queue.forEach { item ->
                    remaining.remove(item.startMs)?.let(ordered::add)
                }
                ordered + remaining.values.sortedBy { it.timeMs }
            } else {
                flags
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Start time of the slice that is playing (or under the playhead). */
    val currentSliceStartMs: StateFlow<Long?> = combine(
        flags, positionMs, queueLabel, queue, queueIndex,
    ) { flags, position, label, queue, index ->
        if (label == LABEL_SHUFFLED || label == LABEL_ORDERED) {
            queue.getOrNull(index)?.startMs
        } else {
            flags.sortedBy { it.timeMs }.lastOrNull { it.timeMs <= position }?.timeMs
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            current.map { it?.trackId }.distinctUntilChanged().collectLatest { trackId ->
                _track.value = null
                _waveform.value = null
                _pendingSilence.value = emptyList()
                _progress.value = null
                if (trackId == null) return@collectLatest
                val entity = library.track(trackId) ?: return@collectLatest
                _track.value = entity
                val cached = analysis.cached(trackId)
                if (cached != null) {
                    _waveform.value = cached
                } else {
                    _waveform.value = analysis.getOrAnalyze(entity)
                    _track.value = library.track(trackId) ?: entity
                }
            }
        }
        viewModelScope.launch {
            analysis.progress.collect { progressMap ->
                val trackId = current.value?.trackId ?: return@collect
                _progress.value = progressMap[trackId]
            }
        }
        viewModelScope.launch {
            analysis.failures.collect { failures ->
                val trackId = current.value?.trackId ?: return@collect
                if (failures.containsKey(trackId)) _progress.value = null
            }
        }
    }

    fun toggle() = controller.toggle()
    fun play() = controller.play()
    fun pause() = controller.pause()
    fun next() = controller.next()
    fun previous() = controller.previous()
    fun seekTo(ms: Long) = controller.seekTo(ms)
    fun seekBy(deltaMs: Long) = controller.seekBy(deltaMs)

    /** Toggles between shuffled and natural playback order for the slices. */
    fun toggleSegmentsShuffle() {
        val item = current.value ?: return
        val durationMs = media.value?.durationMs ?: track.value?.durationMs ?: return
        val shuffled = !segmentsShuffled.value
        val segments = SegmentPlayback.segments(flags.value, durationMs).let {
            if (shuffled) SegmentPlayback.shuffled(it) else it
        }
        if (segments.isEmpty()) return
        controller.setQueue(
            segments.map { item.copy(startMs = it.startMs, endMs = it.endMs) },
            0,
            if (shuffled) LABEL_SHUFFLED else LABEL_ORDERED,
        )
    }

    /** Plays the slice that starts at the tapped flag, even when paused. */
    fun playSlice(flag: FlagItem) {
        val item = current.value ?: return
        val durationMs = media.value?.durationMs ?: track.value?.durationMs ?: return
        val segments = SegmentPlayback.segments(flags.value.sortedBy { it.timeMs }, durationMs)
        val target = segments.firstOrNull { it.startMs == flag.timeMs } ?: return
        val label = if (segmentsShuffled.value) LABEL_SHUFFLED else LABEL_ORDERED
        val queueItems = if (queueLabel.value == LABEL_SHUFFLED || queueLabel.value == LABEL_ORDERED) {
            queue.value
        } else {
            segments.map { item.copy(startMs = it.startMs, endMs = it.endMs) }
        }
        val index = queueItems.indexOfFirst { it.startMs == target.startMs }
        if (index < 0) return
        controller.playQueue(queueItems, index, label)
    }

    fun addFlagAtPlayhead(title: String) {
        val trackId = current.value?.trackId ?: return
        val time = positionMs.value
        viewModelScope.launch { annotations.addFlag(trackId, time, title) }
    }

    fun addFlagAt(timeMs: Long, title: String) {
        val trackId = current.value?.trackId ?: return
        viewModelScope.launch { annotations.addFlag(trackId, timeMs, title) }
    }

    fun updateFlag(id: Long, timeMs: Long, title: String) {
        viewModelScope.launch { annotations.updateFlag(id, timeMs, title) }
    }

    fun deleteFlag(id: Long) {
        viewModelScope.launch { annotations.deleteFlag(id) }
    }

    fun addNoteAtPlayhead(body: String) {
        val trackId = current.value?.trackId ?: return
        val time = positionMs.value
        viewModelScope.launch { annotations.addNote(trackId, time, body) }
    }

    fun addNoteAt(timeMs: Long, body: String) {
        val trackId = current.value?.trackId ?: return
        viewModelScope.launch { annotations.addNote(trackId, timeMs, body) }
    }

    fun updateNote(id: Long, timeMs: Long, body: String) {
        viewModelScope.launch { annotations.updateNote(id, timeMs, body) }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { annotations.deleteNote(id) }
    }

    fun detectSilence() {
        val waveform = _waveform.value ?: return
        if (_detecting.value) return
        _pendingSilence.value = emptyList()
        viewModelScope.launch {
            _detecting.value = true
            val values = settings.value
            _pendingSilence.value = SilenceDetector.detect(
                waveform = waveform,
                thresholdDb = values.silenceThresholdDb,
                minDurationMs = values.silenceMinDurationMs,
                includeEdges = values.includeEdgeSilence,
            )
            _detecting.value = false
        }
    }

    fun dismissSilence() {
        _pendingSilence.value = emptyList()
    }

    fun acceptSilence(regions: List<SilenceRegion>) {
        val trackId = current.value?.trackId ?: return
        _pendingSilence.value = emptyList()
        viewModelScope.launch {
            // A second detection replaces the generated set; named slices stay.
            annotations.deleteAutomaticFlags(trackId)
            val manual = annotations.flagsOnce(trackId)
            // A slice begins at every flag, so keep the audio from the start of
            // the track addressable when gap flags are added automatically.
            if (manual.none { it.timeMs == 0L }) {
                annotations.addFlag(trackId, 0L, "Start", automatic = true)
            }
            annotations.addSilenceFlags(trackId, regions, manual.size + 1)
        }
    }

    fun retryAnalysis() {
        val entity = _track.value ?: return
        analysis.invalidate(entity.id)
        _waveform.value = null
        viewModelScope.launch {
            _waveform.value = analysis.getOrAnalyze(entity)
            _track.value = library.track(entity.id) ?: entity
        }
    }

    fun exportNotes(uri: android.net.Uri) {
        val trackId = current.value?.trackId ?: return
        viewModelScope.launch {
            try {
                val ok = exportManager.exportTrackMarkdown(uri, trackId)
                _message.value = if (ok) "Notes exported" else "Nothing to export"
            } catch (t: Throwable) {
                _message.value = t.message ?: "Export failed"
            }
        }
    }

    fun clearMessage() {
        _message.value = null
    }
}
