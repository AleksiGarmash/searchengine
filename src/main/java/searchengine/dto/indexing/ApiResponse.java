package searchengine.dto.indexing;

import lombok.Data;

@Data
public class ApiResponse {
    private boolean result;
    private String error;

    public static ApiResponse ok() {
        ApiResponse response = new ApiResponse();
        response.result = true;
        return response;
    }

    public static ApiResponse error(String message) {
        ApiResponse response = new ApiResponse();
        response.result = false;
        response.error = message;
        return response;
    }
}
