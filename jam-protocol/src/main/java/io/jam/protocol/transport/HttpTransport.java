package io.jam.protocol.transport;

import io.jam.common.url.JamURL;
import io.jam.protocol.RpcException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * HTTP transport backed by the JDK HttpClient, with basic SSE streaming support.
 */
public class HttpTransport implements Transport {

    private final HttpClient httpClient;

    public HttpTransport() {
        this(HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(30))
                .build());
    }

    public HttpTransport(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    @Override
    public Client connect(JamURL url) {
        return new HttpClientAdapter(httpClient);
    }

    private static final class HttpClientAdapter implements Client {

        private final HttpClient client;

        private HttpClientAdapter(HttpClient client) {
            this.client = client;
        }

        @Override
        public Response execute(Request request) {
            try {
                HttpRequest httpRequest = build(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                HttpResponse<String> response = client.send(httpRequest,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                return new Response(response.statusCode(), response.headers().map(), response.body());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RpcException("HTTP request interrupted: " + request.url(), e);
            } catch (Exception e) {
                throw new RpcException("HTTP request failed: " + request.url(), e);
            }
        }

        @Override
        public void stream(Request request, StreamListener listener) {
            try {
                HttpRequest httpRequest = build(request, HttpResponse.BodyHandlers.ofInputStream());
                HttpResponse<java.io.InputStream> response = client.send(httpRequest,
                        HttpResponse.BodyHandlers.ofInputStream());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    listener.onError(new RpcException("HTTP stream failed with status " + response.statusCode()));
                    return;
                }
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (line.startsWith("data:")) {
                            line = line.substring("data:".length()).trim();
                        }
                        if (!line.isEmpty()) {
                            listener.onData(line);
                        }
                    }
                }
                listener.onComplete();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                listener.onError(e);
            } catch (Exception e) {
                listener.onError(e);
            }
        }

        private HttpRequest build(Request request, HttpResponse.BodyHandler<?> handler) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(request.url()))
                    .timeout(Duration.ofSeconds(180));
            for (Map.Entry<String, String> header : request.headers().entrySet()) {
                builder.header(header.getKey(), header.getValue());
            }
            if ("GET".equals(request.method()) || request.body() == null) {
                builder.GET();
            } else {
                builder.method(request.method(),
                        HttpRequest.BodyPublishers.ofString(request.body(), StandardCharsets.UTF_8));
            }
            return builder.build();
        }
    }
}
