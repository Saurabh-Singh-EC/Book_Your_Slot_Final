package com.tdd.bookyourslot.integration.support;

import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/** The emails the app sent, read from the tests' Mailpit through its API (https://mailpit.axllent.org/docs/api-v1/). */
public final class Mailbox {

    /** One received email. */
    public record Email(String from, String to, String subject, String text) {
    }

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final GenericContainer<?> mailpit;
    private final ObjectMapper objectMapper;

    Mailbox(GenericContainer<?> mailpit, ObjectMapper objectMapper) {
        this.mailpit = mailpit;
        this.objectMapper = objectMapper;
    }

    /**
     * The newest email to this address with this subject; waits up to 10 seconds, as emails are sent in the
     * background. The subject matters: an address can get several kinds of email (verification, reset).
     */
    public Email latestTo(String address, String subject) throws Exception {
        Instant deadline = Instant.now().plusSeconds(10);
        while (Instant.now().isBefore(deadline)) {
            Optional<Email> email = find(address, subject);
            if (email.isPresent()) {
                return email.get();
            }
            Thread.sleep(100);
        }
        throw new AssertionError("No email '" + subject + "' to " + address + " within 10 seconds");
    }

    /** The newest email to this address with this subject, if there is one now. */
    public Optional<Email> find(String address, String subject) throws Exception {
        return newest("to:\"" + address + "\" subject:\"" + subject + "\"");
    }

    /** The newest email to this address of any kind, if there is one now. */
    public Optional<Email> find(String address) throws Exception {
        return newest("to:\"" + address + "\"");
    }

    /** How many emails to this address with this subject arrived so far. */
    public int count(String address, String subject) throws Exception {
        return get("/api/v1/search?query=" + URLEncoder.encode("to:\"" + address + "\" subject:\"" + subject + "\"",
                StandardCharsets.UTF_8)).path("messages").size();
    }

    private Optional<Email> newest(String query) throws Exception {
        JsonNode messages = get("/api/v1/search?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8))
                .path("messages");
        if (messages.isEmpty()) {
            return Optional.empty();
        }
        JsonNode message = get("/api/v1/message/" + messages.get(0).path("ID").asString());
        JsonNode from = message.path("From");
        return Optional.of(new Email(
                from.path("Name").asString() + " <" + from.path("Address").asString() + ">",
                message.path("To").get(0).path("Address").asString(),
                message.path("Subject").asString(),
                message.path("Text").asString()));
    }

    private JsonNode get(String path) throws Exception {
        URI uri = URI.create("http://" + mailpit.getHost() + ":" + mailpit.getMappedPort(8025) + path);
        HttpResponse<String> response = HTTP.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        return objectMapper.readTree(response.body());
    }
}
