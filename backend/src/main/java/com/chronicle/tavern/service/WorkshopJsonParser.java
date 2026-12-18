package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fault-tolerant structured JSON parser for AI Workshop outputs.
 * Supports stripping Markdown code fences, extracting JSON from conversational wrappers,
 * and performing basic JSON repairs (comments, trailing commas, unescaped control chars,
 * single quotes, and mild bracket truncation).
 */
@Component
public class WorkshopJsonParser {

    private static final Pattern FENCED_BLOCK_PATTERN = Pattern.compile(
            "```(?:[a-zA-Z0-9_-]+)?\\s*\\R([\\s\\S]*?)```",
            Pattern.MULTILINE
    );

    private final ObjectMapper strictMapper;
    private final ObjectMapper lenientMapper;

    public WorkshopJsonParser(ObjectMapper objectMapper) {
        this.strictMapper = objectMapper;
        this.lenientMapper = JsonMapper.builder()
                .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
                .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
                .enable(JsonReadFeature.ALLOW_SINGLE_QUOTES)
                .enable(JsonReadFeature.ALLOW_UNQUOTED_FIELD_NAMES)
                .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
                .enable(JsonReadFeature.ALLOW_BACKSLASH_ESCAPING_ANY_CHARACTER)
                .build();
    }

    public record ParsedJsonResult(JsonNode root, boolean repaired) {
    }

    public ParsedJsonResult parseObject(String rawContent) {
        if (rawContent == null || rawContent.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "上游模型未返回有效的 JSON 草稿内容");
        }

        String withoutBom = stripBom(rawContent).trim();

        // Pass 1: Strict direct parse (ideal clean JSON)
        JsonNode strict = tryParseObject(strictMapper, withoutBom);
        if (strict != null) {
            return new ParsedJsonResult(strict, false);
        }

        // Pass 2: Strip Markdown fences or extract balanced JSON object from prose
        String extracted = extractCandidateJson(withoutBom);
        JsonNode extractedStrict = tryParseObject(strictMapper, extracted);
        if (extractedStrict != null) {
            return new ParsedJsonResult(extractedStrict, true);
        }

        // Pass 3: Basic JSON repair + lenient parse
        String repaired = repairJsonText(extracted);
        JsonNode lenient = tryParseObject(lenientMapper, repaired);
        if (lenient != null) {
            return new ParsedJsonResult(lenient, true);
        }

        // Pass 4: Try auto-closing mildly truncated braces/brackets
        String closed = autoCloseDelimiters(repaired);
        JsonNode closedNode = tryParseObject(lenientMapper, closed);
        if (closedNode != null) {
            return new ParsedJsonResult(closedNode, true);
        }

        throw new BusinessException(
                HttpStatus.BAD_GATEWAY,
                "模型返回的内容无法解析为有效的结构化草稿 JSON，请重试或切换其他模型"
        );
    }

    /**
     * Cleans up single-field AI polish output (strips accidental markdown code fences or BOM).
     */
    public String cleanPlainTextOutput(String rawContent) {
        if (rawContent == null) {
            return "";
        }
        String text = stripBom(rawContent).trim();
        Matcher matcher = FENCED_BLOCK_PATTERN.matcher(text);
        if (matcher.matches()) {
            text = matcher.group(1).trim();
        } else if (text.startsWith("```")) {
            text = stripLeadingTrailingFence(text);
        }
        return text.trim();
    }

    private JsonNode tryParseObject(ObjectMapper mapper, String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return null;
        }
        try {
            JsonNode node = mapper.readTree(candidate);
            if (node != null && node.isObject()) {
                return node;
            }
            return null;
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private String extractCandidateJson(String text) {
        // 1. Prefer fenced code block containing a JSON object
        Matcher matcher = FENCED_BLOCK_PATTERN.matcher(text);
        String bestBlock = null;
        while (matcher.find()) {
            String block = matcher.group(1).trim();
            if (block.contains("{")) {
                bestBlock = block;
                break;
            }
        }
        String working = bestBlock != null ? bestBlock : stripLeadingTrailingFence(text);

        // 2. Extract from first '{' to matching '}' (or last '}' if unbalanced)
        int firstBrace = working.indexOf('{');
        if (firstBrace < 0) {
            return working.trim();
        }
        int matchingClose = findMatchingBrace(working, firstBrace);
        if (matchingClose > firstBrace) {
            return working.substring(firstBrace, matchingClose + 1).trim();
        }
        int lastBrace = working.lastIndexOf('}');
        if (lastBrace > firstBrace) {
            return working.substring(firstBrace, lastBrace + 1).trim();
        }
        return working.substring(firstBrace).trim();
    }

    private String stripLeadingTrailingFence(String text) {
        String working = text.trim();
        if (working.startsWith("```")) {
            int firstNewline = working.indexOf('\n');
            if (firstNewline >= 0) {
                working = working.substring(firstNewline + 1);
            } else {
                working = working.substring(3);
            }
            working = working.trim();
            if (working.endsWith("```")) {
                working = working.substring(0, working.length() - 3);
            }
        }
        return working.trim();
    }

    private int findMatchingBrace(String text, int startIdx) {
        int depth = 0;
        boolean inString = false;
        char quoteChar = '"';
        boolean escaped = false;
        for (int i = startIdx; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == quoteChar) {
                    inString = false;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                inString = true;
                quoteChar = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private String repairJsonText(String input) {
        if (input == null) {
            return "";
        }
        String noComments = stripCommentsOutsideStrings(input);
        String escapedControls = escapeControlCharsInStrings(noComments);
        return removeTrailingCommas(escapedControls).trim();
    }

    private String stripCommentsOutsideStrings(String input) {
        StringBuilder out = new StringBuilder(input.length());
        boolean inString = false;
        char quoteChar = '"';
        boolean escaped = false;
        int len = input.length();

        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == quoteChar) {
                    inString = false;
                }
                continue;
            }

            if (c == '"' || c == '\'') {
                inString = true;
                quoteChar = c;
                out.append(c);
            } else if (c == '/' && i + 1 < len && input.charAt(i + 1) == '/') {
                i += 2;
                while (i < len && input.charAt(i) != '\n' && input.charAt(i) != '\r') {
                    i++;
                }
                if (i < len) {
                    out.append(input.charAt(i));
                }
            } else if (c == '/' && i + 1 < len && input.charAt(i + 1) == '*') {
                i += 2;
                while (i + 1 < len && !(input.charAt(i) == '*' && input.charAt(i + 1) == '/')) {
                    i++;
                }
                i++; // skip '/'
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private String escapeControlCharsInStrings(String input) {
        StringBuilder out = new StringBuilder(input.length());
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (!inString) {
                if (c == '"') {
                    inString = true;
                }
                out.append(c);
                continue;
            }
            if (escaped) {
                out.append(c);
                escaped = false;
            } else if (c == '\\') {
                out.append(c);
                escaped = true;
            } else if (c == '"') {
                inString = false;
                out.append(c);
            } else if (c == '\n') {
                out.append("\\n");
            } else if (c == '\r') {
                // skip CR when followed by LF, otherwise escape
                if (i + 1 >= input.length() || input.charAt(i + 1) != '\n') {
                    out.append("\\n");
                }
            } else if (c == '\t') {
                out.append("\\t");
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private String removeTrailingCommas(String input) {
        StringBuilder out = new StringBuilder(input.length());
        boolean inString = false;
        char quoteChar = '"';
        boolean escaped = false;
        int len = input.length();

        for (int i = 0; i < len; i++) {
            char c = input.charAt(i);
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == quoteChar) {
                    inString = false;
                }
                continue;
            }
            if (c == '"' || c == '\'') {
                inString = true;
                quoteChar = c;
                out.append(c);
            } else if (c == ',') {
                int next = i + 1;
                while (next < len && Character.isWhitespace(input.charAt(next))) {
                    next++;
                }
                if (next < len && (input.charAt(next) == '}' || input.charAt(next) == ']')) {
                    // Drop trailing comma
                    continue;
                }
                out.append(c);
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private String autoCloseDelimiters(String input) {
        if (input == null || input.isBlank()) {
            return input;
        }
        Deque<Character> stack = new ArrayDeque<>();
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                stack.push('}');
            } else if (c == '[') {
                stack.push(']');
            } else if (c == '}' || c == ']') {
                if (!stack.isEmpty() && stack.peek() == c) {
                    stack.pop();
                }
            }
        }

        StringBuilder sb = new StringBuilder(input.trim());
        if (inString) {
            sb.append('"');
        }
        while (!sb.isEmpty() && sb.charAt(sb.length() - 1) == ',') {
            sb.setLength(sb.length() - 1);
        }
        while (!stack.isEmpty()) {
            sb.append(stack.pop());
        }
        return sb.toString();
    }

    private String stripBom(String text) {
        String s = text;
        while (s.startsWith("\uFEFF")) {
            s = s.substring(1);
        }
        return s;
    }
}
