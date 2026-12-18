package com.chronicle.tavern.service.gateway;

import java.util.List;

public record LlmWorkshopRequest(
        String prompt,
        List<String> tags,
        String styleHint
) {
}
