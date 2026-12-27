package com.syncdoc.backend.compiler;

import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

@Service
public class HtmlSanitizerService {

    private static final Pattern SAFE_LANG_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,24}$");

    private final PolicyFactory policy;

    public HtmlSanitizerService() {
        this.policy = new HtmlPolicyBuilder()
                .allowElements(
                        "article", "h1", "h2", "h3", "h4", "h5", "h6",
                        "p", "br", "strong", "em", "u", "s", "code", "pre",
                        "ul", "ol", "li", "span"
                )
                .allowAttributes("class", "data-block-id").onElements(
                        "article", "h1", "h2", "h3", "h4", "h5", "h6",
                        "p", "pre", "code", "ul", "ol", "li", "span"
                )
                .allowAttributes("data-block-type").onElements("p")
                .requireRelNofollowOnLinks()
                .toFactory();
    }

    public String sanitize(String rawHtml) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return "<article data-block-id=\"empty\"></article>";
        }
        return policy.sanitize(rawHtml);
    }

    public String sanitizeLanguageClass(String lang) {
        if (lang == null || lang.isBlank()) {
            return "plaintext";
        }
        String trimmed = lang.trim().toLowerCase();
        return SAFE_LANG_PATTERN.matcher(trimmed).matches() ? trimmed : "plaintext";
    }
}
