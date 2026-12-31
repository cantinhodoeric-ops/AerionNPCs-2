package pt.aerion;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/** Só no cliente: traduz para a língua do jogo. Se falhar, fica o texto original. */
public class Tradutor {
    private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    static CompletableFuture<String> traduzir(String texto) {
        String lingua = Minecraft.getInstance().getLanguageManager().getSelected();
        if (lingua.startsWith("pt_")) return CompletableFuture.completedFuture(texto);
        String alvo = lingua.equals("zh_cn") ? "zh-CN" : lingua.startsWith("zh_") ? "zh-TW" : lingua.split("_")[0];
        String chave = alvo + "|" + texto;
        String pronta = CACHE.get(chave);
        if (pronta != null) return CompletableFuture.completedFuture(pronta);
        String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&dt=t&tl=" + alvo
                + "&q=" + URLEncoder.encode(texto, StandardCharsets.UTF_8);
        HttpRequest pedido = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).build();
        return HTTP.sendAsync(pedido, HttpResponse.BodyHandlers.ofString()).thenApply(r -> {
            StringBuilder s = new StringBuilder();
            for (JsonElement parte : JsonParser.parseString(r.body()).getAsJsonArray().get(0).getAsJsonArray())
                s.append(parte.getAsJsonArray().get(0).getAsString());
            CACHE.put(chave, s.toString());
            return s.toString();
        }).exceptionally(e -> texto);
    }
}
