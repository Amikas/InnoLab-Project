package at.fhtw.ctfbackend.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Validated staging status returned to the admin UI.
 *
 * <p>Only these fields ever leave the backend. The host helper's response is
 * parsed and rebuilt here so arbitrary or unexpected payload fields cannot
 * reach the browser.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record StagingStatusDto(
    String state,
    String expiresAt,
    String release,
    String url
) {
    public static final String DISABLED = "disabled";

    public static StagingStatusDto disabled() {
        return new StagingStatusDto(DISABLED, null, null, null);
    }
}
