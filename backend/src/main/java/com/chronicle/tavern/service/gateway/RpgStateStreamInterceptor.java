package com.chronicle.tavern.service.gateway;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Sliding-tail-buffer stream interceptor that silently strips trailing RPG state blocks
 * (&lt;rpg_state&gt;...&lt;/rpg_state&gt; or legacy &lt;!--RPG_STATE_START--&gt;...&lt;!--RPG_STATE_END--&gt;)
 * from streamed LLM deltas so zero tag characters ever leak into prose token events,
 * even when tag boundaries are fragmented arbitrarily across SSE chunks.
 */
public final class RpgStateStreamInterceptor {

    private static final Logger log = LoggerFactory.getLogger(RpgStateStreamInterceptor.class);

    public static final String PRIMARY_START_TAG = "<rpg_state>";
    public static final String PRIMARY_END_TAG = "</rpg_state>";
    public static final String LEGACY_START_TAG = "<!--RPG_STATE_START-->";
    public static final String LEGACY_END_TAG = "<!--RPG_STATE_END-->";

    private static final List<TagPair> SUPPORTED_TAGS = List.of(
            new TagPair(PRIMARY_START_TAG, PRIMARY_END_TAG, true),
            new TagPair(LEGACY_START_TAG, LEGACY_END_TAG, false)
    );

    private static final Pattern TRAILING_COMMA_PATTERN = Pattern.compile(",\\s*([}\\]])");
    private static final TypeReference<Map<String, Object>> MAP_TYPE_REF = new TypeReference<>() {};

    private record TagPair(String start, String end, boolean ignoreCase) {
    }

    private final ObjectMapper objectMapper;
    private final Consumer<LlmStreamEvent> eventConsumer;
    private final StringBuilder proseBuffer = new StringBuilder();
    private final StringBuilder rpgBuffer = new StringBuilder();
    private boolean inRpgBlock = false;
    private TagPair activeTagPair = null;

    public RpgStateStreamInterceptor(ObjectMapper objectMapper, Consumer<LlmStreamEvent> eventConsumer) {
        this.objectMapper = objectMapper;
        this.eventConsumer = eventConsumer;
    }

    public void acceptDelta(String delta) {
        if (delta == null || delta.isEmpty()) {
            return;
        }
        if (inRpgBlock) {
            rpgBuffer.append(delta);
            drainRpgBuffer();
        } else {
            proseBuffer.append(delta);
            drainProseBuffer();
        }
    }

    public void finish() {
        if (!inRpgBlock) {
            if (!proseBuffer.isEmpty()) {
                eventConsumer.accept(LlmStreamEvent.chunk(proseBuffer.toString()));
                proseBuffer.setLength(0);
            }
            return;
        }

        // Stream ended while inside an unclosed <rpg_state> block: parse leniently or report malformed
        TagPair tagPair = activeTagPair != null ? activeTagPair : SUPPORTED_TAGS.get(0);
        String leftover = rpgBuffer.toString().trim();
        rpgBuffer.setLength(0);
        inRpgBlock = false;
        activeTagPair = null;

        if (!leftover.isEmpty()) {
            emitParsedOrMalformed(leftover, tagPair);
        } else {
            eventConsumer.accept(LlmStreamEvent.rpgStateMalformed(tagPair.start()));
        }
    }

    private void drainProseBuffer() {
        while (!inRpgBlock && !proseBuffer.isEmpty()) {
            MatchStart earliest = findEarliestStartTag(proseBuffer);
            if (earliest != null) {
                if (earliest.index() > 0) {
                    eventConsumer.accept(LlmStreamEvent.chunk(proseBuffer.substring(0, earliest.index())));
                }
                String afterMarker = proseBuffer.substring(earliest.index() + earliest.pair().start().length());
                proseBuffer.setLength(0);
                inRpgBlock = true;
                activeTagPair = earliest.pair();
                rpgBuffer.append(afterMarker);
                drainRpgBuffer();
                return;
            }

            int holdback = computeMaxHoldback(proseBuffer);
            int safeLen = proseBuffer.length() - holdback;
            if (safeLen > 0) {
                eventConsumer.accept(LlmStreamEvent.chunk(proseBuffer.substring(0, safeLen)));
                proseBuffer.delete(0, safeLen);
            }
            return;
        }
    }

    private void drainRpgBuffer() {
        while (inRpgBlock && activeTagPair != null) {
            int endIdx = indexOfMarker(rpgBuffer, activeTagPair.end(), activeTagPair.ignoreCase());
            if (endIdx < 0) {
                return;
            }
            TagPair matchedPair = activeTagPair;
            String jsonInside = rpgBuffer.substring(0, endIdx).trim();
            String afterEnd = rpgBuffer.substring(endIdx + matchedPair.end().length());
            rpgBuffer.setLength(0);
            inRpgBlock = false;
            activeTagPair = null;

            if (!jsonInside.isEmpty()) {
                emitParsedOrMalformed(jsonInside, matchedPair);
            } else {
                eventConsumer.accept(LlmStreamEvent.rpgStateMalformed(matchedPair.start() + matchedPair.end()));
            }

            // Ignore pure whitespace trailing after the closing RPG state tag
            if (!afterEnd.isBlank()) {
                proseBuffer.append(afterEnd);
                drainProseBuffer();
            }
        }
    }

    private void emitParsedOrMalformed(String rawInner, TagPair pair) {
        String cleaned = stripMarkdownFences(rawInner);
        String rawBlock = pair.start() + "\n" + cleaned + "\n" + pair.end();
        Map<String, Object> parsed = tryParseJsonObject(cleaned);
        if (parsed != null) {
            eventConsumer.accept(LlmStreamEvent.rpgState(parsed, rawBlock));
        } else {
            log.warn("Malformed RPG state JSON inside {} block: {}", pair.start(), truncate(rawInner, 140));
            eventConsumer.accept(LlmStreamEvent.rpgStateMalformed(rawBlock));
        }
    }

    private Map<String, Object> tryParseJsonObject(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(candidate, MAP_TYPE_REF);
        } catch (JsonProcessingException firstEx) {
            String fixed = TRAILING_COMMA_PATTERN.matcher(candidate).replaceAll("$1");
            if (!fixed.equals(candidate)) {
                try {
                    return objectMapper.readValue(fixed, MAP_TYPE_REF);
                } catch (JsonProcessingException ignored) {
                    return null;
                }
            }
            return null;
        }
    }

    private record MatchStart(int index, TagPair pair) {
    }

    private static MatchStart findEarliestStartTag(StringBuilder buffer) {
        MatchStart best = null;
        for (TagPair pair : SUPPORTED_TAGS) {
            int idx = indexOfMarker(buffer, pair.start(), pair.ignoreCase());
            if (idx >= 0 && (best == null || idx < best.index())) {
                best = new MatchStart(idx, pair);
            }
        }
        return best;
    }

    private static int computeMaxHoldback(StringBuilder buffer) {
        int maxHoldback = 0;
        for (TagPair pair : SUPPORTED_TAGS) {
            int holdback = longestMarkerPrefixSuffix(buffer, pair.start(), pair.ignoreCase());
            if (holdback > maxHoldback) {
                maxHoldback = holdback;
            }
        }
        return maxHoldback;
    }

    private static int indexOfMarker(StringBuilder buffer, String marker, boolean ignoreCase) {
        int bufLen = buffer.length();
        int mLen = marker.length();
        if (mLen == 0 || bufLen < mLen) {
            return -1;
        }
        int limit = bufLen - mLen;
        for (int i = 0; i <= limit; i++) {
            boolean match = true;
            for (int j = 0; j < mLen; j++) {
                if (!charsEqual(buffer.charAt(i + j), marker.charAt(j), ignoreCase)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return i;
            }
        }
        return -1;
    }

    private static int longestMarkerPrefixSuffix(StringBuilder buffer, String marker, boolean ignoreCase) {
        int maxPossible = Math.min(buffer.length(), marker.length() - 1);
        for (int k = maxPossible; k >= 1; k--) {
            boolean match = true;
            int offset = buffer.length() - k;
            for (int i = 0; i < k; i++) {
                if (!charsEqual(buffer.charAt(offset + i), marker.charAt(i), ignoreCase)) {
                    match = false;
                    break;
                }
            }
            if (match) {
                return k;
            }
        }
        return 0;
    }

    private static boolean charsEqual(char a, char b, boolean ignoreCase) {
        if (a == b) {
            return true;
        }
        return ignoreCase && Character.toLowerCase(a) == Character.toLowerCase(b);
    }

    private static String stripMarkdownFences(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline >= 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            } else {
                trimmed = trimmed.substring(3);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        String singleLine = s.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= maxLen ? singleLine : singleLine.substring(0, maxLen) + "...";
    }
}
