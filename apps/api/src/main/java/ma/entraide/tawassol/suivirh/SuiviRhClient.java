package ma.entraide.tawassol.suivirh;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import ma.entraide.tawassol.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Client en lecture seule de l'API interne de Suivi RH (congés et déplacements d'une personne).
 * Authentification par jeton (X-Internal-Secret) ou par signature HMAC-SHA256 (le secret ne circule pas).
 * Les réponses contiennent des données sensibles : elles ne sont JAMAIS écrites dans les journaux, seulement gardées
 * quelques minutes en mémoire (jamais sur disque ni en base).
 */
@Component
public class SuiviRhClient {
    private static final int CACHE_MAX = 2000;

    private record Entree(long expireMs, JsonNode valeur) {}

    private final String baseUrl;
    private final String token;
    private final String secret;
    private final Duration cacheTtl;
    private final Duration timeout;
    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, Entree> cache = new ConcurrentHashMap<>();

    @Autowired
    public SuiviRhClient(@Value("${tawassol.suivirh.base-url:}") String baseUrl, @Value("${tawassol.suivirh.token:}") String token,
                         @Value("${tawassol.suivirh.secret:}") String secret, @Value("${tawassol.suivirh.cache-ttl:5m}") Duration cacheTtl,
                         @Value("${tawassol.suivirh.timeout:8s}") Duration timeout, ObjectMapper json, Clock clock) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.replaceAll("/+$", "");
        this.token = token == null ? "" : token.trim();
        this.secret = secret == null ? "" : secret.trim();
        this.cacheTtl = cacheTtl; this.timeout = timeout; this.json = json; this.clock = clock;
        this.http = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }

    public boolean configure() { return !baseUrl.isEmpty() && (!token.isEmpty() || !secret.isEmpty()); }

    /** GET d'un chemin relatif à l'URL de base (ex. « /conges/personne/123 »). Un 404 donne une liste vide. */
    public JsonNode get(String chemin) {
        if (!configure()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SUIVIRH_NON_CONFIGURE", "La connexion à Suivi RH n'est pas configurée");
        long now = clock.millis();
        Entree e = cache.get(chemin);
        if (e != null && e.expireMs() > now) return e.valeur();
        JsonNode r = appeler(chemin);
        if (cache.size() >= CACHE_MAX) purger(now);
        cache.put(chemin, new Entree(now + cacheTtl.toMillis(), r));
        return r;
    }

    /** Oublie la copie en mémoire d'un chemin (après une correction côté Suivi RH par exemple). */
    public void oublier(String chemin) { cache.remove(chemin); }

    private void purger(long now) {
        Iterator<Map.Entry<String, Entree>> it = cache.entrySet().iterator();
        while (it.hasNext()) if (it.next().getValue().expireMs() <= now) it.remove();
        if (cache.size() >= CACHE_MAX) cache.clear();
    }

    private JsonNode appeler(String chemin) {
        URI uri = URI.create(baseUrl + chemin);
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(timeout).GET().header("Accept", "application/json");
        if (!secret.isEmpty()) {
            String ts = String.valueOf(clock.millis() / 1000);
            String requestUri = uri.getRawPath() + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
            b.header("X-Internal-Timestamp", ts).header("X-Internal-Signature", signer("GET|" + requestUri + "|" + ts + "|"));
        } else {
            b.header("X-Internal-Secret", token);
        }
        HttpResponse<byte[]> r;
        try {
            r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw indisponible();
        } catch (IOException ex) {
            throw indisponible();
        }
        int s = r.statusCode();
        if (s == 404) return json.createArrayNode();
        if (s == 401 || s == 403) throw new ApiException(HttpStatus.BAD_GATEWAY, "SUIVIRH_ACCES_REFUSE", "Suivi RH a refusé l'accès (jeton, signature ou adresse IP du serveur)");
        if (s == 429) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SUIVIRH_TROP_DE_REQUETES", "Suivi RH est momentanément saturé, réessayez dans une minute");
        if (s < 200 || s >= 300) throw indisponible();
        try {
            return json.readTree(new String(r.body(), StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw indisponible();
        }
    }

    private static ApiException indisponible() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "SUIVIRH_INDISPONIBLE", "Suivi RH est momentanément indisponible");
    }

    private String signer(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }
}
