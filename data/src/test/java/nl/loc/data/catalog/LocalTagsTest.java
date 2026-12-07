package nl.loc.data.catalog;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import nl.loc.data.event.Category;
import nl.loc.data.publication.OccurrenceIdentityRegistry;
import nl.loc.data.tagging.ContentTag;
import nl.loc.data.tagging.TagRepository;
import nl.loc.data.weather.WeatherRepository;
import org.junit.jupiter.api.Test;

class LocalTagsTest {

    private final TagRepository tagRepository = mock(TagRepository.class);
    private final CatalogImportService service = new CatalogImportService(
            mock(CatalogEventTimeSlotRepository.class), mock(CatalogEventLocationRepository.class),
            mock(CatalogEventRepository.class), mock(CatalogEventImageRepository.class),
            mock(CatalogEventOrganizerRepository.class), mock(CatalogCategoryRepository.class),
            mock(CatalogEventCategoryRepository.class), mock(WeatherRepository.class), tagRepository,
            mock(CatalogSourceLock.class), mock(CatalogPresenceService.class), mock(OccurrenceIdentityRegistry.class));

    @Test
    void storesTheCategoryCopyAsCategoryAndTheTicketmasterGenreAsSource() {
        CatalogEvent event = mock(CatalogEvent.class);
        when(event.getId()).thenReturn(7L);

        service.syncLocalTags(event, List.of(Category.MUSIC_AND_NIGHTLIFE), List.of(ContentTag.ROCK));

        verify(tagRepository).replaceCategoryTags(7L, List.of(ContentTag.LIVE_MUSIC));
        verify(tagRepository).replaceSourceTags(7L, List.of(ContentTag.ROCK));
    }

    @Test
    void clearsSourceTagsWhenTheSourceHasNone() {
        CatalogEvent event = mock(CatalogEvent.class);
        when(event.getId()).thenReturn(7L);

        service.syncLocalTags(event, List.of(), null);

        verify(tagRepository).replaceCategoryTags(7L, List.of(ContentTag.OTHER));
        verify(tagRepository).replaceSourceTags(7L, List.of());
    }
}
