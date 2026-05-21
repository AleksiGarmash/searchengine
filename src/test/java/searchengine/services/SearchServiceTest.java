package searchengine.services;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import searchengine.dto.search.SearchResponse;
import searchengine.lemmatizer.LemmaAnalyzer;
import searchengine.model.*;
import searchengine.repository.IndexRepository;
import searchengine.repository.LemmaRepository;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;
import searchengine.services.impl.SearchServiceImpl;

import java.time.LocalDateTime;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SearchServiceTest {

    @Mock private SiteRepository siteRepository;
    @Mock private LemmaRepository lemmaRepository;
    @Mock private IndexRepository indexRepository;
    @Mock private PageRepository pageRepository;
    @Mock private LemmaAnalyzer lemmaAnalyzer;

    @InjectMocks
    private SearchServiceImpl searchService;

    private Site site;
    private Page page;
    private Lemma lemma;

    @BeforeEach
    void setUp() {
        site = Site.builder()
                .id(1).url("https://example.com").name("Example")
                .status(Status.INDEXED).statusTime(LocalDateTime.now()).build();

        page = Page.builder()
                .id(1).site(site).path("/test")
                .code(200).content("<html><title>Test</title><body>Тест</body></html>")
                .build();

        lemma = Lemma.builder()
                .id(1).site(site).lemma("тест").frequency(1).build();
    }

    // Валидация

    @Test
    @DisplayName("search: пустой query → error")
    void search_emptyQuery_returnsError() {
        SearchResponse result = searchService.search("", null, 0, 20);
        assertThat(result.isResult()).isFalse();
        assertThat(result.getError()).isEqualTo("Задан пустой поисковый запрос");
        verifyNoInteractions(siteRepository);
    }

    @Test
    @DisplayName("search: null query → error")
    void search_nullQuery_returnsError() {
        assertThat(searchService.search(null, null, 0, 20).isResult()).isFalse();
    }

    @Test
    @DisplayName("search: сайт не найден → error")
    void search_siteNotFound_returnsError() {
        when(siteRepository.findByUrl("https://unknown.com")).thenReturn(Optional.empty());
        SearchResponse result = searchService.search("тест", "https://unknown.com", 0, 20);
        assertThat(result.isResult()).isFalse();
        assertThat(result.getError()).contains("не найден");
    }

    @Test
    @DisplayName("search: сайт в статусе INDEXING → error")
    void search_siteNotIndexed_returnsError() {
        Site indexingSite = Site.builder().id(2).url("https://example.com")
                .name("Ex").status(Status.INDEXING).statusTime(LocalDateTime.now()).build();
        when(siteRepository.findByUrl("https://example.com")).thenReturn(Optional.of(indexingSite));
        SearchResponse result = searchService.search("тест", "https://example.com", 0, 20);
        assertThat(result.isResult()).isFalse();
        assertThat(result.getError()).contains("не проиндексирован");
    }

    @Test
    @DisplayName("search: лемматизатор вернул пустой набор → error")
    void search_noLemmasExtracted_returnsError() {
        // FIX: убран лишний стаб siteRepository.findByUrl — getLemmasSet вызывается раньше
        when(siteRepository.findAll()).thenReturn(List.of(site));
        when(lemmaAnalyzer.getLemmasSet("or and")).thenReturn(Collections.emptySet());
        SearchResponse result = searchService.search("or and", null, 0, 20);
        assertThat(result.isResult()).isFalse();
    }

    // Успешный поиск

    @Test
    @DisplayName("search: страницы найдены → result=true, данные заполнены")
    void search_pagesFound_returnsResults() {
        Index index = Index.builder().id(1).page(page).lemma(lemma).rank(3.5f).build();

        when(siteRepository.findAll()).thenReturn(List.of(site));
        when(lemmaAnalyzer.getLemmasSet("тест")).thenReturn(Set.of("тест"));
        when(pageRepository.countBySite(site)).thenReturn(10);
        when(lemmaRepository.findBySiteAndLemmaIn(eq(site), anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByLemma(lemma)).thenReturn(List.of(index));
        when(lemmaRepository.findAllByLemmasIn(anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByPageInAndLemmaIn(anyList(), anyList())).thenReturn(List.of(index));
        when(lemmaAnalyzer.cleanHtml(any())).thenReturn("Тест страница");
        when(lemmaAnalyzer.getNormalForms(anyString())).thenReturn(List.of("тест"));

        SearchResponse result = searchService.search("тест", null, 0, 20);

        assertThat(result.isResult()).isTrue();
        assertThat(result.getCount()).isEqualTo(1);
        assertThat(result.getData()).hasSize(1);
        assertThat(result.getData().get(0).getUri()).isEqualTo("/test");
        assertThat(result.getData().get(0).getSite()).isEqualTo("https://example.com");
    }

    @Test
    @DisplayName("search: страницы не найдены → result=true, count=0")
    void search_noPagesFound_returnsEmptySuccess() {
        when(siteRepository.findAll()).thenReturn(List.of(site));
        when(lemmaAnalyzer.getLemmasSet("несуществующее")).thenReturn(Set.of("несуществующий"));
        when(pageRepository.countBySite(site)).thenReturn(10);
        when(lemmaRepository.findBySiteAndLemmaIn(eq(site), anyList())).thenReturn(Collections.emptyList());

        SearchResponse result = searchService.search("несуществующее", null, 0, 20);

        assertThat(result.isResult()).isTrue();
        assertThat(result.getCount()).isEqualTo(0);
        assertThat(result.getData()).isEmpty();
    }

    // Пагинация

    @Test
    @DisplayName("search: offset=1 limit=1 из 2 → 1 элемент в data, total=2")
    void search_pagination_returnsCorrectSlice() {
        Page page2 = Page.builder().id(2).site(site).path("/test2")
                .code(200).content("<html><title>T2</title><body>Тест два</body></html>").build();
        Index idx1 = Index.builder().id(1).page(page).lemma(lemma).rank(5f).build();
        Index idx2 = Index.builder().id(2).page(page2).lemma(lemma).rank(2f).build();

        when(siteRepository.findAll()).thenReturn(List.of(site));
        when(lemmaAnalyzer.getLemmasSet("тест")).thenReturn(Set.of("тест"));
        when(pageRepository.countBySite(site)).thenReturn(10);
        when(lemmaRepository.findBySiteAndLemmaIn(eq(site), anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByLemma(lemma)).thenReturn(List.of(idx1, idx2));
        when(lemmaRepository.findAllByLemmasIn(anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByPageInAndLemmaIn(anyList(), anyList())).thenReturn(List.of(idx1, idx2));
        when(lemmaAnalyzer.cleanHtml(any())).thenReturn("Тест страница");
        when(lemmaAnalyzer.getNormalForms(anyString())).thenReturn(List.of("тест"));

        SearchResponse result = searchService.search("тест", null, 1, 1);

        assertThat(result.getCount()).isEqualTo(2);
        assertThat(result.getData()).hasSize(1);
    }

    // Релевантность

    @Test
    @DisplayName("search: страница с большим rank идёт первой")
    void search_higherRankFirst() {
        Page page2 = Page.builder().id(2).site(site).path("/low")
                .code(200).content("<html><title>Low</title><body>Тест</body></html>").build();
        Index highIdx = Index.builder().id(1).page(page).lemma(lemma).rank(10f).build();
        Index lowIdx  = Index.builder().id(2).page(page2).lemma(lemma).rank(1f).build();

        when(siteRepository.findAll()).thenReturn(List.of(site));
        when(lemmaAnalyzer.getLemmasSet("тест")).thenReturn(Set.of("тест"));
        when(pageRepository.countBySite(site)).thenReturn(10);
        when(lemmaRepository.findBySiteAndLemmaIn(eq(site), anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByLemma(lemma)).thenReturn(List.of(highIdx, lowIdx));
        when(lemmaRepository.findAllByLemmasIn(anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByPageInAndLemmaIn(anyList(), anyList())).thenReturn(List.of(highIdx, lowIdx));
        when(lemmaAnalyzer.cleanHtml(any())).thenReturn("Тест");
        when(lemmaAnalyzer.getNormalForms(anyString())).thenReturn(List.of("тест"));

        SearchResponse result = searchService.search("тест", null, 0, 20);

        assertThat(result.getData().get(0).getRelevance())
                .isGreaterThan(result.getData().get(1).getRelevance());
        assertThat(result.getData().get(0).getUri()).isEqualTo("/test");
    }

    @Test
    @DisplayName("search: максимальная относительная релевантность = 1.0")
    void search_maxRelevanceIsOne() {
        Index index = Index.builder().id(1).page(page).lemma(lemma).rank(5f).build();

        when(siteRepository.findAll()).thenReturn(List.of(site));
        when(lemmaAnalyzer.getLemmasSet("тест")).thenReturn(Set.of("тест"));
        when(pageRepository.countBySite(site)).thenReturn(10);
        when(lemmaRepository.findBySiteAndLemmaIn(eq(site), anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByLemma(lemma)).thenReturn(List.of(index));
        when(lemmaRepository.findAllByLemmasIn(anyList())).thenReturn(List.of(lemma));
        when(indexRepository.findByPageInAndLemmaIn(anyList(), anyList())).thenReturn(List.of(index));
        when(lemmaAnalyzer.cleanHtml(any())).thenReturn("Тест");
        when(lemmaAnalyzer.getNormalForms(anyString())).thenReturn(List.of("тест"));

        SearchResponse result = searchService.search("тест", null, 0, 20);

        assertThat(result.getData().get(0).getRelevance()).isEqualTo(1.0);
    }
}