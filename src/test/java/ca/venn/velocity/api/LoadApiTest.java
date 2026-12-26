package ca.venn.velocity.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntFunction;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Sends real HTTP requests. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@ActiveProfiles("api")
@ExtendWith(OutputCaptureExtension.class)
class LoadApiTest {
    private static final String MONDAY = "2026-01-05T12:00:00Z";
    private static final String ACCEPTED = "{\"id\":\"1\",\"customer_id\":\"c\",\"accepted\":true}";
    private static final String DECLINED = "{\"id\":\"1\",\"customer_id\":\"c\",\"accepted\":false}";

    private final HttpClient httpClient = HttpClient.newHttpClient();
    @Value("${local.server.port}") int port;
    @Autowired JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearHistory() {
        jdbcTemplate.update("DELETE FROM load_attempt");
        jdbcTemplate.update("DELETE FROM customer");
    }

    @Test
    void acceptsOrDeclinesALoad() throws Exception {
        assertResponse(post(load("1", "$5000.00", MONDAY)), 200, ACCEPTED);
        assertResponse(post(load("2", "$0.01", MONDAY)), 200, DECLINED.replace("\"1\"", "\"2\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"$5000.00", "$5000.01"})
    void repeatedLoadGetsTheStoredDecision(String amount) throws Exception {
        String loadJson = load("1", amount, "2026-01-05T12:00:00.123456789Z");
        String firstBody = post(loadJson).body();

        // The day's limit is used up now, so deciding again would decline the accepted load.
        assertResponse(post(loadJson), 200, firstBody);
        assertResponse(post(load("1", amount, "2026-01-05T14:00:00.123456789+02:00")), 200, firstBody);
        assertThat(storedLoads()).isEqualTo(1);
    }

    @Test
    void repeatedIdWithADifferentAmountOrTimeIsAConflict() throws Exception {
        post(load("1", "$1.00", MONDAY));

        assertThat(post(load("1", "$2.00", MONDAY)).statusCode()).isEqualTo(409);
        assertThat(post(load("1", "$1.00", "2026-01-05T12:00:01Z")).statusCode()).isEqualTo(409);
        assertResponse(post(load("1", "$1.00", MONDAY)), 200, ACCEPTED);
        assertThat(storedLoads()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "", "null", "[]", "{secret", "{} {}",
            "{\"id\":\"secret\"}",
            "{\"id\":\"secret\",\"customer_id\":\"c\",\"load_amount\":\"$0.00\",\"time\":\"" + MONDAY + "\"}",
            "{\"id\":\"secret\",\"customer_id\":\"c\",\"load_amount\":\"$1.00\",\"time\":\"secret\"}",
            "{\"id\":\"secret\",\"customer_id\":\"c\",\"load_amount\":\"$1.00\",\"load_amount\":\"$2.00\",\"time\":\""
                    + MONDAY + "\"}"})
    void invalidRequestIsRejectedWithoutRepeatingItsContent(String body, CapturedOutput console) throws Exception {
        HttpResponse<String> response = post(body);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(response.body()).doesNotContain("secret");
        assertThat(console).doesNotContain("secret");
        assertThat(storedLoads()).isZero();
    }

    @Test
    void tooLongRequestIsRejected() throws Exception {
        assertThat(post(load("1", "$" + "9".repeat(1_000_000) + ".00", MONDAY)).statusCode()).isEqualTo(400);
        assertThat(post(load("1", "$1.00", MONDAY) + " ".repeat(100_000)).statusCode()).isEqualTo(400);
        assertThat(storedLoads()).isZero();
    }

    @Test
    @Timeout(30)
    void simultaneousRequestsCannotExceedTheLimits() {
        List<HttpResponse<String>> responses = postTogether(12, i -> load("load" + i, "$2000.00", MONDAY));

        assertThat(responses).allMatch(response -> response.statusCode() == 200);
        assertThat(responses).filteredOn(response -> response.body().contains("\"accepted\":true")).hasSize(2);
    }

    @Test
    @Timeout(30)
    void simultaneousCopiesOfOneLoadGetTheSameAnswer() {
        List<HttpResponse<String>> responses = postTogether(12, i -> load("1", "$5000.00", MONDAY));

        assertThat(responses).allSatisfy(response -> assertResponse(response, 200, ACCEPTED));
        assertThat(storedLoads()).isEqualTo(1);
    }

    @Test
    void providedFileGetsTheSameAnswersAsInFileMode() throws Exception {
        List<String> answers = new ArrayList<>();
        List<Integer> otherStatuses = new ArrayList<>();
        for (String loadJson : Files.readAllLines(Path.of("test-data/input/00-provided.txt"))) {
            HttpResponse<String> response = post(loadJson);
            if (response.statusCode() == 200) {
                answers.add(response.body());
            } else {
                otherStatuses.add(response.statusCode());
            }
        }

        assertThat(answers).isEqualTo(Files.readAllLines(Path.of("test-data/expected-output/00-provided.txt")));
        // The file repeats load 6928 of customer 562 with another amount and time.
        assertThat(otherStatuses).containsExactly(409);
    }

    private static String load(String id, String amount, String time) {
        return """
                {"id":"%s","customer_id":"c","load_amount":"%s","time":"%s"}""".formatted(id, amount, time);
    }

    private HttpResponse<String> post(String body) throws IOException, InterruptedException {
        return httpClient.send(request(body), BodyHandlers.ofString());
    }

    private List<HttpResponse<String>> postTogether(int count, IntFunction<String> body) {
        List<CompletableFuture<HttpResponse<String>>> requests = IntStream.range(0, count)
                .mapToObj(i -> httpClient.sendAsync(request(body.apply(i)), BodyHandlers.ofString()))
                .toList();
        return requests.stream().map(CompletableFuture::join).toList();
    }

    private HttpRequest request(String body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/loads"))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(body))
                .build();
    }

    private long storedLoads() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM load_attempt", Long.class);
    }

    private static void assertResponse(HttpResponse<String> response, int status, String body) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.body()).isEqualTo(body);
    }
}
