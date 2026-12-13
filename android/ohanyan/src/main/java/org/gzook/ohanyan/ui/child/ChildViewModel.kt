package org.gzook.ohanyan.ui.child

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.gzook.ohanyan.SchoolApp
import org.gzook.ohanyan.data.Cached
import org.gzook.ohanyan.data.model.AbsenceReport
import org.gzook.ohanyan.data.model.Child
import org.gzook.ohanyan.data.model.JournalMonth
import org.gzook.ohanyan.data.model.JournalSubject
import org.gzook.ohanyan.data.model.ScheduleGrid
import org.gzook.ohanyan.data.model.Semester
import org.gzook.ohanyan.data.model.TaskDto
import org.gzook.ohanyan.ui.AppError
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.toAppError
import java.time.LocalDate
import java.time.YearMonth

class ChildViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val repo = (app as SchoolApp).repository
    private val childId: String = checkNotNull(handle["childId"])

    val child: StateFlow<Child?> = repo.child(childId).stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        repo.children.value.find { it.id == childId },
    )

    val today: LocalDate = LocalDate.now()

    // Schedule: one weekly grid; the selected weekday is 1 (Mon) .. 5 (Fri).
    private val _schedule = MutableStateFlow<UiState<ScheduleGrid>>(UiState.Loading)
    val schedule = _schedule.asStateFlow()
    private val _scheduleRefreshing = MutableStateFlow(false)
    val scheduleRefreshing = _scheduleRefreshing.asStateFlow()
    private val _scheduleDay = MutableStateFlow(today.dayOfWeek.value.let { if (it > 5) 1 else it })
    val scheduleDay = _scheduleDay.asStateFlow()
    private var scheduleJob: Job? = null

    // Homework: the API serves a month at a time, so months are kept here and
    // filtered down to the selected date.
    private val _date = MutableStateFlow(today)
    val date = _date.asStateFlow()
    private val _homework = MutableStateFlow<UiState<List<TaskDto>>>(UiState.Loading)
    val homework = _homework.asStateFlow()
    private val _homeworkRefreshing = MutableStateFlow(false)
    val homeworkRefreshing = _homeworkRefreshing.asStateFlow()
    private val months = mutableMapOf<YearMonth, UiState.Success<List<TaskDto>>>()
    private var homeworkJob: Job? = null

    // Absences: one report per semester. The semester list comes first, since
    // the server needs a semester id; until one is chosen its preselected one is used.
    private val _semesters = MutableStateFlow<List<Semester>>(emptyList())
    val semesters = _semesters.asStateFlow()
    private val _semesterId = MutableStateFlow<String?>(null)
    val semesterId = _semesterId.asStateFlow()
    private val _absences = MutableStateFlow<UiState<AbsenceReport>>(UiState.Loading)
    val absences = _absences.asStateFlow()
    private val _absencesRefreshing = MutableStateFlow(false)
    val absencesRefreshing = _absencesRefreshing.asStateFlow()
    private var absencesJob: Job? = null

    // Journal: one month at a time. As with absences, the month list comes first
    // and its preselected (current) month is used until another is chosen.
    private val _journalMonths = MutableStateFlow<List<JournalMonth>>(emptyList())
    val journalMonths = _journalMonths.asStateFlow()
    private val _monthId = MutableStateFlow<String?>(null)
    val monthId = _monthId.asStateFlow()
    private val _journal = MutableStateFlow<UiState<List<JournalSubject>>>(UiState.Loading)
    val journal = _journal.asStateFlow()
    private val _journalRefreshing = MutableStateFlow(false)
    val journalRefreshing = _journalRefreshing.asStateFlow()
    private var journalJob: Job? = null

    init {
        loadSchedule()
        loadHomework()
        loadAbsences()
        loadJournal()
        // An edit that switches the child to another portal account makes everything shown stale.
        viewModelScope.launch {
            child.mapNotNull { it?.userName?.lowercase() }.distinctUntilChanged().drop(1).collect {
                loadSchedule()
                months.clear()
                loadHomework()
                _semesters.value = emptyList()
                _semesterId.value = null
                loadAbsences()
                _journalMonths.value = emptyList()
                _monthId.value = null
                loadJournal()
            }
        }
    }

    fun selectScheduleDay(day: Int) {
        _scheduleDay.value = day
    }

    /**
     * Shows the cached schedule at once (unless [refresh]), then fetches a fresh
     * one; the refresh indicator runs while cached data is on screen.
     */
    fun loadSchedule(refresh: Boolean = false) {
        scheduleJob?.cancel()
        scheduleJob = viewModelScope.launch {
            try {
                if (!refresh) {
                    _schedule.value = repo.cachedSchedule(childId)?.let { UiState.Success(it.data) } ?: UiState.Loading
                }
                _scheduleRefreshing.value = refresh || _schedule.value is UiState.Success
                _schedule.value = UiState.Success(repo.schedule(childId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _schedule.value = fallback(e) { repo.cachedSchedule(childId) }
            } finally {
                // A cancelled load leaves the indicator to the load that replaced it.
                if (isActive) _scheduleRefreshing.value = false
            }
        }
    }

    fun selectDate(date: LocalDate) {
        if (date == _date.value) return
        _date.value = date
        loadHomework()
    }

    /**
     * A month already fetched this session is shown from memory. Otherwise the
     * cached copy is shown while a fresh one is fetched.
     */
    fun loadHomework(refresh: Boolean = false) {
        val month = YearMonth.from(_date.value)
        homeworkJob?.cancel()
        if (refresh) months.clear()
        val known = months[month]
        if (known != null && known.offlineSince == null) {
            _homework.value = known.onSelectedDate()
            return
        }
        homeworkJob = viewModelScope.launch {
            try {
                if (!refresh) {
                    val shown = known ?: repo.cachedTasks(childId, month)?.let { UiState.Success(it.data) }
                    _homework.value = shown?.copy(offlineSince = null)?.onSelectedDate() ?: UiState.Loading
                }
                _homeworkRefreshing.value = refresh || _homework.value is UiState.Success
                val fresh = UiState.Success(repo.tasks(childId, month))
                months[month] = fresh
                if (YearMonth.from(_date.value) == month) _homework.value = fresh.onSelectedDate()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val state = fallback(e) { repo.cachedTasks(childId, month) }
                if (state is UiState.Success) months[month] = state
                if (YearMonth.from(_date.value) == month) {
                    _homework.value = if (state is UiState.Success) state.onSelectedDate() else state
                }
            } finally {
                // A cancelled load leaves the indicator to the load that replaced it.
                if (isActive) _homeworkRefreshing.value = false
            }
        }
    }

    fun selectSemester(id: String) {
        if (id == _semesterId.value) return
        _semesterId.value = id
        loadAbsences()
    }

    /**
     * Shows the cached report at once (unless [refresh]), then fetches a fresh
     * one. Without a chosen semester the list is loaded first (cached, then
     * fresh) and its preselected semester taken.
     */
    fun loadAbsences(refresh: Boolean = false) {
        absencesJob?.cancel()
        absencesJob = viewModelScope.launch {
            var semester = _semesterId.value
            try {
                if (semester == null) {
                    _absences.value = UiState.Loading
                    repo.cachedSemesters(childId)?.let { useSemesters(it.data) }
                    semester = _semesterId.value
                }
                if (semester != null && !refresh) {
                    _absences.value = repo.cachedAbsences(childId, semester)?.let { UiState.Success(it.data) } ?: UiState.Loading
                }
                _absencesRefreshing.value = refresh || _absences.value is UiState.Success
                if (refresh || _semesters.value.isEmpty() || semester == null) {
                    useSemesters(repo.semesters(childId))
                    semester = _semesterId.value
                }
                _absences.value = semester?.let { UiState.Success(repo.absences(childId, it)) }
                    ?: UiState.Success(AbsenceReport(0, emptyList()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cachedSemester = semester
                _absences.value = if (cachedSemester == null) UiState.Error(e.toAppError())
                else fallback(e) { repo.cachedAbsences(childId, cachedSemester) }
            } finally {
                // A cancelled load leaves the indicator to the load that replaced it.
                if (isActive) _absencesRefreshing.value = false
            }
        }
    }

    /** Takes a new semester list; a choice no longer in it falls back to the preselected semester. */
    private fun useSemesters(list: List<Semester>) {
        _semesters.value = list
        if (list.none { it.id == _semesterId.value }) {
            _semesterId.value = (list.find { it.preSelected } ?: list.lastOrNull())?.id
        }
    }

    fun selectMonth(id: String) {
        if (id == _monthId.value) return
        _monthId.value = id
        loadJournal()
    }

    /**
     * Shows the cached month at once (unless [refresh]), then fetches a fresh
     * one. Without a chosen month the month list is loaded first (cached, then
     * fresh) and its preselected month taken.
     */
    fun loadJournal(refresh: Boolean = false) {
        journalJob?.cancel()
        journalJob = viewModelScope.launch {
            var month = _monthId.value
            try {
                if (month == null) {
                    _journal.value = UiState.Loading
                    repo.cachedJournalMonths(childId)?.let { useMonths(it.data) }
                    month = _monthId.value
                }
                if (month != null && !refresh) {
                    _journal.value = repo.cachedJournal(childId, month)?.let { UiState.Success(it.data) } ?: UiState.Loading
                }
                _journalRefreshing.value = refresh || _journal.value is UiState.Success
                if (refresh || _journalMonths.value.isEmpty() || month == null) {
                    useMonths(repo.journalMonths(childId))
                    month = _monthId.value
                }
                _journal.value = UiState.Success(month?.let { repo.journal(childId, it) } ?: emptyList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val cachedMonth = month
                _journal.value = if (cachedMonth == null) UiState.Error(e.toAppError())
                else fallback(e) { repo.cachedJournal(childId, cachedMonth) }
            } finally {
                // A cancelled load leaves the indicator to the load that replaced it.
                if (isActive) _journalRefreshing.value = false
            }
        }
    }

    /** Takes a new month list; a choice no longer in it falls back to the preselected month. */
    private fun useMonths(list: List<JournalMonth>) {
        _journalMonths.value = list
        if (list.none { it.id == _monthId.value }) {
            _monthId.value = (list.find { it.preSelected } ?: list.lastOrNull())?.id
        }
    }

    /**
     * After a failed fetch: the cached copy marked as offline when the network
     * or server is at fault, otherwise the error itself.
     */
    private suspend fun <T> fallback(e: Exception, cached: suspend () -> Cached<T>?): UiState<T> {
        val error = e.toAppError()
        if (error is AppError.NoNetwork || error is AppError.Server) {
            cached()?.let { return UiState.Success(it.data, offlineSince = it.savedAt) }
        }
        return UiState.Error(error)
    }

    private fun UiState.Success<List<TaskDto>>.onSelectedDate(): UiState.Success<List<TaskDto>> {
        val key = _date.value.toString()
        return copy(data = data.filter { it.date.take(10) == key })
    }

    fun remove(onDone: () -> Unit) {
        viewModelScope.launch {
            repo.removeChild(childId)
            onDone()
        }
    }
}
