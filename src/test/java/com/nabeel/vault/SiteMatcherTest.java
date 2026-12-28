package com.nabeel.vault;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SiteMatcherTest {
    @Test
    public void matchesTheSiteAndItsSubdomains() {
        assertTrue(SiteMatcher.matches("github.com", "https://github.com/login"));
        assertTrue(SiteMatcher.matches("github.com", "https://gist.github.com"));
        assertTrue(SiteMatcher.matches("https://www.github.com/", "https://github.com"));
        assertTrue(SiteMatcher.matches("localhost", "http://localhost:3000"));
    }

    @Test
    public void rejectsLookalikes() {
        assertFalse(SiteMatcher.matches("github.com", "https://github.com.evil.example"));
        assertFalse(SiteMatcher.matches("github.com", "https://notgithub.com"));
        assertFalse(SiteMatcher.matches("github.com", "https://evil.example/github.com"));
        assertFalse(SiteMatcher.matches("github.com", "https://github.com@evil.example"));
        assertFalse(SiteMatcher.matches("login.github.com", "https://github.com"));
        assertFalse(SiteMatcher.matches("com", "https://github.com"));
    }

    @Test
    public void rejectsPlainHttpAndOddAddresses() {
        assertFalse(SiteMatcher.matches("github.com", "http://github.com"));
        assertFalse(SiteMatcher.matches("github.com", "file:///github.com"));
        assertFalse(SiteMatcher.matches("github.com", "not a url"));
        assertFalse(SiteMatcher.matches("github.com", null));
        assertFalse(SiteMatcher.matches("", "https://github.com"));
    }

    @Test
    public void sharedHostsDoNotShareLogins() {
        assertFalse(SiteMatcher.matches("github.io", "https://someone-else.github.io"));
        assertTrue(SiteMatcher.matches("mine.github.io", "https://mine.github.io"));
    }

    @Test
    public void versionOneShortNamesStillWork() {
        assertTrue(SiteMatcher.matches("netflix", "https://www.netflix.com/login"));
        assertTrue(SiteMatcher.matches("Steam", "https://store.steampowered.com/login"));
        assertFalse(SiteMatcher.matches("netflix", "https://netflix.evil.example"));
    }

    @Test
    public void normalizesWhatPeopleType() {
        assertEquals("github.com", SiteMatcher.normalize(" HTTPS://www.GitHub.com:443/login?x=1 "));
        assertEquals("xn--bcher-kva.example", SiteMatcher.normalize("bücher.example"));
        assertEquals("netflix", SiteMatcher.normalize("Netflix"));
    }
}
