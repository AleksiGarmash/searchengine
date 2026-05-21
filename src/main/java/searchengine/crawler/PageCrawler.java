package searchengine.crawler;

import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import searchengine.model.Page;
import searchengine.model.Site;
import searchengine.repository.PageRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.RecursiveAction;
import java.util.concurrent.atomic.AtomicBoolean;

@AllArgsConstructor
@Slf4j
public class PageCrawler extends RecursiveAction {

    private Site site;
    private String path;
    private Set<String> visitedPaths;
    private PageRepository pageRepository;
    private String userAgent;
    private String referrer;
    private AtomicBoolean stopFlag;
    private PageIndexCallback indexCallback;


    @Override
    protected void compute() {

        if (stopFlag.get()) return;

        synchronized (visitedPaths) {
            if (visitedPaths.contains(path)) return;
            visitedPaths.add(path);
        }

        try {
            Thread.sleep(150 + (long) (Math.random() * 350));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }

        try {
            String fullUrl = site.getUrl() + path;
            Connection.Response response = Jsoup.connect(fullUrl)
                    .userAgent(userAgent)
                    .referrer(referrer)
                    .timeout(10_000)
                    .ignoreHttpErrors(true)
                    .execute();

            int statusCode = response.statusCode();
            Document doc = response.parse();
            String html = doc.outerHtml();

            if (statusCode < 400) {
                savePage(path, statusCode, html);
                indexCallback.onPageIndexed(site, path, statusCode, html);
            } else {
                savePage(path, statusCode, html);
            }

            if (stopFlag.get()) return;

            List<PageCrawler> subTasks = new ArrayList<>();
            for (Element link : doc.select("a[href]")) {
                String href = link.attr("abs:href");
                if (!isValidLink(href)) continue;
                String childPath = href.replace(site.getUrl(), "");
                if (childPath.isEmpty()) childPath = "/";
                boolean alreadyVisited;
                synchronized (visitedPaths) {
                    alreadyVisited = visitedPaths.contains(childPath);
                }
                if (!alreadyVisited) {
                    subTasks.add(new PageCrawler(site, childPath, visitedPaths, pageRepository, userAgent, referrer, stopFlag, indexCallback));
                }
            }
            invokeAll(subTasks);
        } catch (IOException e) {
            log.warn("Error crawling {}{}: {}", site.getUrl(), path, e.getMessage());
        }
    }

    public boolean isValidLink(String href) {
        if (href == null || href.isEmpty()) return false;
        if (!href.startsWith(site.getUrl())) return false;
        if (href.contains("#")) return false;
        if (href.matches(".*\\.(jpg|jpeg|png|gif|svg|pdf|doc|docx|xls|zip|rar|mp3|mp4|css|js)$")) return false;
        return true;
    }

    private synchronized void savePage(String path, int code, String content) {
        if (pageRepository.existsBySiteAndPath(site, path)) return;
        Page page = Page.builder()
                .site(site).path(path).code(code).content(content)
                .build();
        pageRepository.save(page);
    }
}
