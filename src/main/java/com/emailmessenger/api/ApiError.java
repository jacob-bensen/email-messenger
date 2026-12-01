package com.emailmessenger.api;

/** The docs/API.md §3 error envelope: {@code {"error": {"code", "message"}}}. */
public record ApiError(Body error) {

    /** docs/API.md §5.8.2; also raised before any handler runs, so the website's advice answers it. */
    public static ApiError attachmentsTooLarge() {
        return of("attachments_too_large",
                "Those attachments are too large. Keep each file under 10 MB and the total under 25 MB.");
    }

    public record Body(String code, String message) {}

    public static ApiError of(String code, String message) {
        return new ApiError(new Body(code, message));
    }
}
