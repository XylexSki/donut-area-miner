package dev.areaminer.command;

import com.google.gson.JsonObject;
import dev.areaminer.AutoAreaMiner;
import dev.areaminer.config.Config;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Posts a short message to the user's own webhook, off the game thread. */
public final class Webhook {
	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private Webhook() {
	}

	public static void send(String message) {
		String url = Config.WEBHOOK.get();
		if (url.isEmpty()) {
			return;
		}
		JsonObject body = new JsonObject();
		body.addProperty("content", "Auto Area Miner: " + message);
		HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
		CLIENT.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((response, error) -> {
			// Never log the address: it is a secret.
			if (error != null) {
				AutoAreaMiner.LOG.warn("Webhook failed: {}", error.getClass().getSimpleName());
			} else if (response.statusCode() >= 300) {
				AutoAreaMiner.LOG.warn("Webhook answered with status {}", response.statusCode());
			}
		});
	}
}
