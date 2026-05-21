package searchengine.services.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Service;
import searchengine.dto.search.SearchResponse;
import searchengine.dto.search.SearchResultItem;
import searchengine.lemmatizer.LemmaAnalyzer;
import searchengine.model.*;
import searchengine.repository.IndexRepository;
import searchengine.repository.LemmaRepository;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;
import searchengine.services.SearchService;

import java.util.*;
import java.util.stream.Collectors;

import static java.util.Map.Entry.comparingByValue;

@Slf4j
@Service
@RequiredArgsConstructor
public class SearchServiceImpl implements SearchService {

    private final SiteRepository siteRepository;
    private final LemmaRepository lemmaRepository;
    private final IndexRepository indexRepository;
    private final PageRepository pageRepository;
    private final LemmaAnalyzer lemmaAnalyzer;

    private final static double FREQ_THRESHOLD = 0.85;
    private final static int SNIPPET_LENGTH = 200;

    @Override
    public SearchResponse search(String query, String site, int offset, int limit) {
        if (query == null || query.isBlank()) {
            return SearchResponse.error("Задан пустой поисковый запрос");
        }

        List<Site> sites = getSiteToSearch(site);
        if (sites.isEmpty()) {
            return SearchResponse.error("Сайт не найден или не проиндексирован");
        }

        boolean allIndexed = sites.stream()
                .allMatch(s -> s.getStatus() == Status.INDEXED);
        if (!allIndexed) {
            return SearchResponse.error("Сайт еще не проиндексирован");
        }

        Set<String> queryLemmas = lemmaAnalyzer.getLemmasSet(query);
        if (queryLemmas.isEmpty()) {
            return SearchResponse.error("Не удалось распознать поисковый запрос");
        }

        List<Page> foundPages = findPagesByLemmas(queryLemmas, sites);
        if (foundPages.isEmpty()) {
            return SearchResponse.success(0, Collections.emptyList());
        }

        List<Lemma> lemmas = lemmaRepository.findAllByLemmasIn(new ArrayList<>(queryLemmas));

        Map<Page, Double> relevanceMap = calcRelevance(foundPages, lemmas);

        double maxRelevance = relevanceMap.values().stream()
                .mapToDouble(Double::doubleValue).max().orElse(1.0);

        List<SearchResultItem> allResults = relevanceMap.entrySet().stream()
                .sorted(Map.Entry.<Page, Double>comparingByValue().reversed())
                .map(e -> buildResultItem(e.getKey(), e.getValue() / maxRelevance, query, queryLemmas))
                .collect(Collectors.toList());

        int total = allResults.size();
        List<SearchResultItem> paginated = allResults.stream()
                .skip(offset)
                .limit(limit)
                .collect(Collectors.toList());

        return SearchResponse.success(total, paginated);
    }

    private List<Site> getSiteToSearch(String siteUrl) {
        if (siteUrl == null || siteUrl.isBlank()) {
            return siteRepository.findAll();
        }

        return siteRepository.findByUrl(siteUrl)
                .map(List::of)
                .orElse(Collections.emptyList());
    }

    private List<Page> findPagesByLemmas(Set<String> queryLemmas, List<Site> sites) {
        List<Page> candidates = new ArrayList<>();

        for (Site site : sites) {
            long totalPages = pageRepository.countBySite(site);

            List<Lemma> sortedLemmas = lemmaRepository
                    .findBySiteAndLemmaIn(site, new ArrayList<>(queryLemmas))
                    .stream()
                    .filter(l -> totalPages == 0 ||
                            (double) l.getFrequency() / totalPages <= FREQ_THRESHOLD)
                    .sorted(Comparator.comparing(Lemma::getFrequency))
                    .collect(Collectors.toList());

            if (sortedLemmas.isEmpty()) continue;

            candidates.addAll(getPagesByLemmas(sortedLemmas));
        }

        return candidates;
    }

    private List<Page> getPagesByLemmas(List<Lemma> sortedLemmas) {
        if (sortedLemmas.isEmpty()) return Collections.emptyList();

        Lemma first = sortedLemmas.get(0);
        List<Page> pages = indexRepository.findByLemma(first).stream()
                .map(Index::getPage)
                .collect(Collectors.toList());

        for (int i = 1; i < sortedLemmas.size() && !pages.isEmpty(); i++) {
            Lemma lemma = sortedLemmas.get(i);
            Set<Integer> pagesId = indexRepository.findByLemma(lemma).stream()
                    .map(index -> index.getPage().getId())
                    .collect(Collectors.toSet());

            pages = pages.stream()
                    .filter(page -> pagesId.contains(page.getId()))
                    .collect(Collectors.toList());
        }

        return pages;
    }

    private Map<Page, Double> calcRelevance(List<Page> pages, List<Lemma> lemmas) {
        Map<Page, Double> relevance = new HashMap<>();
        List<Index> indexes = indexRepository.findByPageInAndLemmaIn(pages, lemmas);

        for (Index index : indexes) {
            relevance.merge(index.getPage(), index.getRank().doubleValue(), Double::sum);
        }

        return relevance;
    }

    private SearchResultItem buildResultItem(Page page, double relevance, String query, Set<String> queryLemmas) {
        String html = page.getContent();
        String title = extractTitle(html);
        String text = lemmaAnalyzer.cleanHtml(html);
        String snippet = buildSnippet(text, queryLemmas, query);

        return SearchResultItem.builder()
                .site(page.getSite().getUrl())
                .siteName(page.getSite().getName())
                .uri(page.getPath())
                .title(title)
                .snippet(snippet)
                .relevance(Math.round(relevance * 100_000.0) / 100_000.0)
                .build();
    }

    private String extractTitle(String html) {
        try {
            String title = Jsoup.parse(html).title();
            return title.isBlank() ? "Без заголовка" : title;
        } catch (Exception e) {
            return "Без заголовка";
        }
    }

    private String buildSnippet(String text, Set<String> queryLemmas, String query) {
        String[] words = text.split("\\s+");
        int bestStart = 0;
        int bestHits = 0;

        for (int i = 0; i < words.length; i++) {
            int hits = 0;
            for (int j = i; j < Math.min(i + 30, words.length); j++) {
                List<String> forms = lemmaAnalyzer.getNormalForms(words[j]);
                if (!Collections.disjoint(forms, queryLemmas)) hits++;
            }
            if (hits > bestHits) {
                bestHits = hits;
                bestStart = i;
            }
        }

        int end = Math.min(bestStart + 30, words.length);
        StringBuilder snippet = new StringBuilder();
        for (int i = bestStart; i < end; i++) {
            List<String> forms = lemmaAnalyzer.getNormalForms(words[i]);
            if (!Collections.disjoint(forms, queryLemmas)) {
                snippet.append("<b>").append(words[i]).append("</b>");
            } else {
                snippet.append(words[i]);
            }

            if (i < end - 1) snippet.append(" ");
        }

        String result = snippet.toString();
        if (result.length() > SNIPPET_LENGTH) {
            result = result.substring(0, SNIPPET_LENGTH) + "...";
        }

        return result;
    }
}
