package br.com.mgpapelaria.mgpos;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;

/**
 * A API do MGspa no servidor escolhido na configuração. O dispositivo vai no cabeçalho X-Pdv (o
 * uuid, que não aparece em lugar nenhum). Não há login: o aparelho se cadastra sozinho, nasce
 * inativo e o Administrador ativa no Negócios. Chamadas bloqueantes: rodar fora da tela.
 */
public class Api {
    private static final int TIMEOUT = 15000;

    public static class Erro extends Exception {
        public final int status;

        Erro(int status, String mensagem) {
            super(mensagem);
            this.status = status;
        }
    }

    private final Context contexto;
    private final String servidor;
    private final String uuid;

    public Api(Context contexto, Config config) {
        this.contexto = contexto.getApplicationContext();
        this.servidor = config.servidor();
        this.uuid = config.uuid();
    }

    public JSONObject get(String caminho, Map<String, String> parametros) throws Erro {
        StringBuilder url = new StringBuilder(servidor).append("/api/").append(caminho);
        if (parametros != null && !parametros.isEmpty()) {
            url.append('?').append(formulario(parametros));
        }
        return chamar("GET", url.toString(), null, null);
    }

    public JSONObject post(String caminho, JSONObject corpo) throws Erro {
        return chamar("POST", servidor + "/api/" + caminho, corpo.toString(), "application/json");
    }

    private JSONObject chamar(String metodo, String url, String corpo, String tipo) throws Erro {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            if (c instanceof HttpsURLConnection) Tls.configurar(contexto, (HttpsURLConnection) c);
            c.setRequestMethod(metodo);
            c.setConnectTimeout(TIMEOUT);
            c.setReadTimeout(TIMEOUT);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("X-Pdv", uuid);
            if (corpo != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", tipo + "; charset=utf-8");
                try (OutputStream out = c.getOutputStream()) {
                    out.write(corpo.getBytes(StandardCharsets.UTF_8));
                }
            }
            int status = c.getResponseCode();
            String texto = ler(status >= 400 ? c.getErrorStream() : c.getInputStream());
            JSONObject json = texto.isEmpty() ? new JSONObject() : new JSONObject(texto);
            if (status >= 400) {
                String mensagem = json.optString("message", "");
                if (mensagem.isEmpty()) mensagem = "O servidor respondeu " + status + ".";
                throw new Erro(status, mensagem);
            }
            return json;
        } catch (Erro e) {
            throw e;
        } catch (java.net.SocketTimeoutException e) {
            throw new Erro(0, "O servidor demorou para responder.");
        } catch (java.io.IOException e) {
            throw new Erro(0, "Falha ao comunicar com o servidor!");
        } catch (Exception e) {
            throw new Erro(0, "Resposta inesperada do servidor.");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String ler(InputStream in) throws java.io.IOException {
        if (in == null) return "";
        try (InputStream entrada = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = entrada.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
    }

    // o encode(String, Charset) só existe a partir do Android 13
    private static String codifica(String texto) {
        try {
            return URLEncoder.encode(texto == null ? "" : texto, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String formulario(Map<String, String> campos) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : campos.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(codifica(e.getKey())).append('=').append(codifica(e.getValue()));
        }
        return sb.toString();
    }
}
