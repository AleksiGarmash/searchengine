package searchengine.crawler;

import searchengine.model.Site;

@FunctionalInterface
public interface PageIndexCallback {
    void onPageIndexed(Site site, String url, int code, String html);
}
