package nl.woolacast.ui.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import nl.woolacast.data.dataset.ChartsDataset
import nl.woolacast.data.dataset.DatasetMover
import nl.woolacast.data.dataset.MediaTip
import nl.woolacast.data.local.DismissedShow
import nl.woolacast.data.local.LocalStore
import nl.woolacast.data.reco.Length
import nl.woolacast.data.reco.RecoRepository
import nl.woolacast.data.reco.Suggestion
import nl.woolacast.domain.Category

data class DiscoverUiState(
    val loading: Boolean = true,
    val country: String = "",
    val movers: List<DatasetMover> = emptyList(),
    val tips: List<MediaTip> = emptyList(),
    val tipCount: Int = 0,
    val outlets: List<String> = emptyList(),
    /** Voorstellen op grond van je eigen bibliotheek. */
    val forYou: List<Suggestion> = emptyList(),
    /** Groot in een ander land, hier nog niet. */
    val abroad: List<Suggestion> = emptyList(),
    /** Losse afleveringen uit de lijsten van jouw genres. */
    val episodes: List<Suggestion> = emptyList(),
    /** De lengte waarop je de afleveringen filtert. */
    val length: Length = Length.ANY,
    /** Stijgers in de genres waar jij in luistert. */
    val myMovers: List<DatasetMover> = emptyList(),
    /** De namen van jouw genres, voor boven de stijgers. */
    val myGenres: List<String> = emptyList(),
    /** Staat er iets in je bibliotheek? Bepaalt of Ontdek naar je smaak vraagt. */
    val hasLibrary: Boolean = true,
    /** De genres die je zelf aanwees. */
    val likedGenres: List<Int> = emptyList(),
    /** De smaakvraag open, ook als je al een bibliotheek hebt. */
    val editingTaste: Boolean = false,
    /** Wat je net wegveegde, om het terug te kunnen zetten. */
    val lastDismissed: Suggestion? = null,
    val order: List<DiscoverSection> = DiscoverOrder.order(emptyMap(), hasLibrary = true)
) {
    /** De afleveringen die bij de gekozen lengte passen. */
    val episodesShown: List<Suggestion> get() = episodes.filter { length.fits(it.entry.durationMillis) }
}

class DiscoverViewModel(
    private val dataset: ChartsDataset,
    private val reco: RecoRepository? = null,
    private val store: LocalStore? = null
) : ViewModel() {

    private val _state = MutableStateFlow(DiscoverUiState())
    val state: StateFlow<DiscoverUiState> = _state.asStateFlow()

    private var picksFor: String? = null

    init {
        // Gekozen genres en de volgorde volgen de opslag, ook als die pas later geladen is.
        store?.let { s ->
            viewModelScope.launch {
                s.likedGenres.collect { liked -> _state.value = _state.value.copy(likedGenres = liked) }
            }
            viewModelScope.launch {
                s.discoverTaps.collect { taps ->
                    _state.value = _state.value.copy(order = DiscoverOrder.order(taps, _state.value.hasLibrary))
                }
            }
        }
    }

    fun load(countryCode: String) {
        if (_state.value.country == countryCode && !_state.value.loading) return
        _state.value = _state.value.copy(
            loading = true, country = countryCode, movers = emptyList(), tips = emptyList(),
            forYou = emptyList(), abroad = emptyList(), episodes = emptyList(), myMovers = emptyList()
        )
        viewModelScope.launch {
            val movers = runCatching { dataset.movers(countryCode) }.getOrDefault(emptyList())
            val tips = runCatching { dataset.tips(countryCode) }.getOrNull()
            _state.value = _state.value.copy(
                loading = false, country = countryCode, movers = movers,
                tips = tips?.entries.orEmpty().take(10),
                tipCount = tips?.count ?: 0,
                outlets = tips?.outlets.orEmpty(),
                myMovers = personalMovers(movers, currentCategories)
            )
        }
        suggest(countryCode)
    }

    private var currentCategories: List<Category> = emptyList()

    /**
     * Alles wat op jou is afgestemd: voorstellen, groot elders, afleveringen en
     * je genres. Het profiel blijft op het toestel.
     */
    private fun suggest(countryCode: String) {
        val repository = reco ?: run {
            setHasLibrary(true)
            return
        }
        picksFor = countryCode
        viewModelScope.launch {
            val picks = runCatching { repository.discover(countryCode) }.getOrNull() ?: return@launch
            if (_state.value.country != countryCode || picksFor != countryCode) return@launch
            currentCategories = picks.categories
            val hasLibrary = picks.hasLibrary
            _state.value = _state.value.copy(
                forYou = picks.forYou,
                abroad = picks.abroad,
                episodes = picks.episodes,
                myGenres = picks.categories.map { it.label },
                myMovers = personalMovers(_state.value.movers, picks.categories),
                hasLibrary = hasLibrary,
                order = DiscoverOrder.order(store?.discoverTaps?.value.orEmpty(), hasLibrary)
            )
        }
    }

    private fun setHasLibrary(value: Boolean) {
        _state.value = _state.value.copy(
            hasLibrary = value,
            order = DiscoverOrder.order(store?.discoverTaps?.value.orEmpty(), value)
        )
    }

    /** Stijgers uit de genrelijsten van jouw genres, grootste sprong eerst. */
    private fun personalMovers(movers: List<DatasetMover>, categories: List<Category>): List<DatasetMover> {
        val ids = categories.mapNotNull { it.appleGenreId }.toSet()
        if (ids.isEmpty()) return emptyList()
        return movers.filter { it.genreId in ids && it.showId != null }.sortedByDescending { it.move }
    }

    fun setLength(length: Length) {
        _state.value = _state.value.copy(length = length)
    }

    /** Iets geopend vanuit een blok: daarmee leert Ontdek welke blokken je gebruikt. */
    fun opened(section: DiscoverSection) {
        val s = store ?: return
        viewModelScope.launch { s.countDiscoverTap(section.key) }
    }

    /** Een voorstel wegvegen. Het verdwijnt meteen; het volgende rekenrondje houdt er rekening mee. */
    fun dismiss(suggestion: Suggestion) {
        val entry = suggestion.entry
        val current = _state.value
        _state.value = current.copy(
            forYou = current.forYou.filterNot { it.entry.id == entry.id },
            abroad = current.abroad.filterNot { it.entry.id == entry.id },
            lastDismissed = suggestion
        )
        val s = store ?: return
        viewModelScope.launch { s.dismissReco(DismissedShow(entry.id, entry.publisher, entry.genre)) }
    }

    /** Toch niet: het voorstel komt terug op zijn plek. */
    fun undoDismiss() {
        val last = _state.value.lastDismissed ?: return
        val current = _state.value
        val forYou = (current.forYou + last).sortedByDescending { it.score }
        _state.value = current.copy(forYou = forYou, lastDismissed = null)
        val s = store ?: return
        viewModelScope.launch { s.undismissReco(last.entry.id) }
    }

    fun forgetDismissed() {
        _state.value = _state.value.copy(lastDismissed = null)
    }

    fun editTaste(open: Boolean) {
        _state.value = _state.value.copy(editingTaste = open)
    }

    /** Je smaak vastleggen en meteen opnieuw rekenen. */
    fun saveTaste(genreIds: List<Int>) {
        val s = store ?: return
        _state.value = _state.value.copy(editingTaste = false, likedGenres = genreIds)
        viewModelScope.launch {
            s.setLikedGenres(genreIds)
            suggest(_state.value.country)
        }
    }
}
