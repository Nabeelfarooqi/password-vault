package com.nabeel.vault;

import java.net.IDN;
import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Decides whether a saved login belongs to the page asking for it.
 *
 * <p>Matching is by whole domain. A login for github.com works on gist.github.com, and never on
 * github.com.evil.example or notgithub.com.
 */
final class SiteMatcher {

    /** Version 1 saved short names. These are the ones whose domain is not simply name.com. */
    private static final Map<String, String> SHORT_NAMES = Map.ofEntries(
            Map.entry("gmail", "google.com"),
            Map.entry("youtube", "google.com"),
            Map.entry("playstation", "sony.com"),
            Map.entry("steam", "steampowered.com"),
            Map.entry("twitter", "x.com"),
            Map.entry("twitch", "twitch.tv"),
            Map.entry("epic", "epicgames.com"),
            Map.entry("riot", "riotgames.com"),
            Map.entry("outlook", "live.com"),
            Map.entry("microsoft", "live.com"));

    /** Unrelated people share these domains, so a login saved for one never matches a subdomain. */
    private static final Set<String> SHARED_SUFFIXES = Set.of(
            "co.uk", "org.uk", "ac.uk", "com.au", "co.nz", "co.jp", "com.br", "co.in", "com.pk",
            "github.io", "gitlab.io", "vercel.app", "netlify.app", "pages.dev", "workers.dev", "web.app",
            "firebaseapp.com", "herokuapp.com", "onrender.com", "blogspot.com", "wixsite.com",
            "amazonaws.com", "cloudfront.net", "azurewebsites.net");

    private SiteMatcher() {
    }

    /** Reduces a URL, host or short name to a lowercase host without "www." or a port. */
    static String normalize(String site) {
        if (site == null) {
            return "";
        }
        String text = site.trim().toLowerCase(Locale.ROOT);
        int scheme = text.indexOf("://");
        if (scheme >= 0) {
            text = text.substring(scheme + 3);
        }
        text = text.split("[/?#]", 2)[0];
        text = text.substring(text.lastIndexOf('@') + 1);
        text = text.replaceFirst(":\\d*$", "").replaceFirst("\\.$", "").replaceFirst("^www\\.(?=.*\\.)", "");
        try {
            return IDN.toASCII(text);
        } catch (IllegalArgumentException e) {
            return text;
        }
    }

    static boolean matches(String savedSite, String pageUrl) {
        String page = secureHost(pageUrl);
        String saved = normalize(savedSite);
        if (page.isEmpty() || saved.isEmpty()) {
            return false;
        }
        if (saved.equals(page)) {
            return true;
        }
        if (!saved.contains(".")) {
            saved = SHORT_NAMES.getOrDefault(saved, saved + ".com");
        }
        return saved.equals(page) || (!SHARED_SUFFIXES.contains(saved) && page.endsWith("." + saved));
    }

    /** The page's host, or an empty string when the page is not safe to fill (plain HTTP). */
    static String secureHost(String pageUrl) {
        try {
            URI uri = URI.create(pageUrl);
            String host = uri.getHost();
            if (host == null) {
                return "";
            }
            boolean local = host.equals("localhost") || host.equals("127.0.0.1");
            boolean secure = "https".equalsIgnoreCase(uri.getScheme())
                    || ("http".equalsIgnoreCase(uri.getScheme()) && local);
            return secure ? normalize(host) : "";
        } catch (IllegalArgumentException | NullPointerException e) {
            return "";
        }
    }
}
