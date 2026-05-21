package searchengine.services.impl;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import searchengine.config.Site;
import searchengine.config.SitesList;
import searchengine.crawler.PageCrawler;
import searchengine.lemmatizer.LemmaAnalyzer;
import searchengine.model.Index;
import searchengine.model.Lemma;
import searchengine.model.Page;
import searchengine.model.Status;
import searchengine.repository.IndexRepository;
import searchengine.repository.LemmaRepository;
import searchengine.repository.PageRepository;
import searchengine.repository.SiteRepository;
import searchengine.services.IndexingService;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
@RequiredArgsConstructor
public class IndexingServiceImpl implements IndexingService {

    private final SitesList sitesList;
    private final SiteRepository siteRepository;
    private final PageRepository pageRepository;
    private final LemmaRepository lemmaRepository;
    private final IndexRepository indexRepository;
    private final LemmaAnalyzer lemmaAnalyzer;

    private final AtomicBoolean indexingInProgress = new AtomicBoolean(false);
    private final AtomicBoolean stopFlag = new AtomicBoolean(false);
    private ExecutorService executor;
    private final List<ForkJoinPool> forkJoinPools = new ArrayList<>();

    @Override
    public boolean startIndexing() {
        if (indexingInProgress.get()) return false;

        indexingInProgress.set(true);
        stopFlag.set(false);
        forkJoinPools.clear();
        executor = Executors.newFixedThreadPool(sitesList.getSites().size());

        for (Site site : sitesList.getSites()) {
            executor.submit(() -> indexSite(site));
        }

        executor.shutdown();
        return true;
    }

    @Override
    public boolean stopIndexing() {
        if (!indexingInProgress.get()) return false;

        stopFlag.set(true);
        forkJoinPools.forEach(ForkJoinPool::shutdown);

        siteRepository.findAll().stream()
                .filter(s -> s.getStatus() == Status.INDEXING)
                .forEach(s -> {
                    s.setStatus(Status.FAILED);
                    s.setLastError("Индексация остановлена пользователем");
                    s.setStatusTime(LocalDateTime.now());
                    siteRepository.save(s);
                });

        indexingInProgress.set(false);
        return true;
    }

    @Override
    @Transactional
    public boolean indexPage(String url) {
        Optional<Site> configSite = sitesList.getSites().stream()
                .filter(s -> url.startsWith(s.getUrl()))
                .findFirst();

        if (configSite.isEmpty()) return false;

        Site cfg = configSite.get();
        searchengine.model.Site site = siteRepository.findByUrl(cfg.getUrl())
                .orElseGet(() -> createSiteEntity(cfg, Status.INDEXED));

        String path = url.replace(cfg.getUrl(), "");
        if (path.isEmpty()) path = "/";

        pageRepository.findBySiteAndPath(site, path).ifPresent(page -> {
            indexRepository.deleteByPage(page);
            pageRepository.delete(page);
        });

        try {
            Document doc = Jsoup.connect(url)
                    .userAgent(sitesList.getUserAgent())
                    .referrer(sitesList.getReferrer())
                    .timeout(10_000)
                    .get();

            String html = doc.outerHtml();
            Page page = Page.builder()
                    .site(site)
                    .path(path)
                    .code(200)
                    .content(html)
                    .build();

            pageRepository.save(page);
            saveIndexData(site, page, html);
            return true;
        } catch (IOException e) {
            log.error("Error indexing page {}: {}", url, e.getMessage());
            return false;
        }
    }

    private void indexSite(Site cfg) {
        try {
            searchengine.model.Site siteEntity = prepareSiteForIndexing(cfg);
            Set<String> visited = ConcurrentHashMap.newKeySet();

            ForkJoinPool pool = new ForkJoinPool();
            synchronized (forkJoinPools) {
                forkJoinPools.add(pool);
            }

            PageCrawler crawler = new PageCrawler(
                    siteEntity, "/", visited, pageRepository,
                    sitesList.getUserAgent(), sitesList.getReferrer(),
                    stopFlag,
                    (site, path, code, html) -> {
                        if (code < 400) saveIndexData(
                                site, pageRepository.findBySiteAndPath(site, path).orElse(null), html
                        );
                    }
            );

            pool.invoke(crawler);

            if (!stopFlag.get()) {
                siteEntity.setStatus(Status.INDEXED);
                siteEntity.setStatusTime(LocalDateTime.now());
                siteRepository.save(siteEntity);
                log.info("ite indexed: {}", cfg.getUrl());
            }
        } catch (Exception e) {
            log.error("Error indexing site {}: {}", cfg.getUrl(), e.getMessage());
            siteRepository.findByUrl(cfg.getUrl()).ifPresent(s -> {
                s.setStatus(Status.FAILED);
                s.setLastError(e.getMessage());
                s.setStatusTime(LocalDateTime.now());
                siteRepository.save(s);
            });
        } finally {
            boolean allDone = sitesList.getSites().stream()
                    .noneMatch(s -> siteRepository.findByUrl(s.getUrl())
                            .map(e -> e.getStatus() == Status.INDEXING)
                            .orElse(false));

            if (allDone) indexingInProgress.set(false);
        }
    }

    @Transactional
    searchengine.model.Site prepareSiteForIndexing(Site cfg) {
        siteRepository.findByUrl(cfg.getUrl()).ifPresent(existing -> {
            lemmaRepository.deleteBySite(existing);
            pageRepository.deleteBySite(existing);
            siteRepository.delete(existing);
        });
        return createSiteEntity(cfg, Status.INDEXING);
    }

    private searchengine.model.Site createSiteEntity(Site cfg, Status status) {
        searchengine.model.Site site = searchengine.model.Site.builder()
                .url(cfg.getUrl())
                .name(cfg.getName())
                .status(status)
                .statusTime(LocalDateTime.now())
                .build();
        return siteRepository.save(site);
    }

    public synchronized void saveIndexData(searchengine.model.Site site, Page page, String html) {
        if (page == null) return;

        String text = lemmaAnalyzer.cleanHtml(html);
        Map<String, Integer> lemmas = lemmaAnalyzer.collectLemmas(text);

        for (Map.Entry<String, Integer> entry : lemmas.entrySet()) {
            String lemmaStr = entry.getKey();
            int count = entry.getValue();

            Lemma lemma = lemmaRepository.findBySiteIdAndLemma(site, lemmaStr)
                    .orElseGet(() -> Lemma.builder()
                            .site(site)
                            .lemma(lemmaStr)
                            .frequency(0)
                            .build());
            lemma.setFrequency(lemma.getFrequency() + 1);
            lemmaRepository.save(lemma);

            Index index = Index.builder()
                    .page(page)
                    .lemma(lemma)
                    .rank((float) count)
                    .build();
            indexRepository.save(index);
        }
        site.setStatusTime(LocalDateTime.now());
        siteRepository.save(site);
    }

    public boolean isIndexingInProgress() {
        return indexingInProgress.get();
    }
}
