package searchengine.dto.search;

import lombok.Data;

import java.util.List;

@Data
public class SearchResponse {
    private boolean result;
    private String error;
    private int count;
    private List<SearchResultItem> data;

    public static SearchResponse success(int count, List<SearchResultItem> data) {
        SearchResponse response = new SearchResponse();
        response.result = true;
        response.count = count;
        response.data = data;
        return response;
    }

    public static SearchResponse error(String message) {
        SearchResponse response = new SearchResponse();
        response.result = false;
        response.error = message;
        return response;
    }
}
