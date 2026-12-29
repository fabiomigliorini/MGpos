package br.com.mgpapelaria.mgpos;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

/**
 * O que o aparelho guarda: o uuid (a senha do dispositivo, gerada uma vez e nunca mostrada), o
 * servidor escolhido e o código do dispositivo em cada servidor (cada banco tem o seu cadastro).
 */
public class Config {
    public static final String PRODUCAO = "https://api.mgpapelaria.com.br";
    public static final String DEV = "https://api-dev.mgpapelaria.com.br";

    private final SharedPreferences prefs;

    public Config(Context contexto) {
        prefs = contexto.getSharedPreferences("mgpos", Context.MODE_PRIVATE);
    }

    public synchronized String uuid() {
        String uuid = prefs.getString("uuid", null);
        if (uuid == null) {
            uuid = UUID.randomUUID().toString();
            prefs.edit().putString("uuid", uuid).apply();
        }
        return uuid;
    }

    /** O endereço do servidor, sem a barra no fim (https://api.mgpapelaria.com.br). */
    public String servidor() {
        return prefs.getString("servidor", PRODUCAO);
    }

    public void servidor(String servidor) {
        prefs.edit().putString("servidor", normaliza(servidor)).apply();
    }

    /** O código do dispositivo no servidor atual; 0 quando ainda não cadastrou nele. */
    public long codpdv() {
        return prefs.getLong("codpdv@" + servidor(), 0);
    }

    public void codpdv(long codpdv) {
        prefs.edit().putLong("codpdv@" + servidor(), codpdv).apply();
    }

    public static String normaliza(String servidor) {
        String s = servidor == null ? "" : servidor.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith("/api")) s = s.substring(0, s.length() - 4);
        if (!s.isEmpty() && !s.startsWith("http://") && !s.startsWith("https://")) s = "https://" + s;
        return s;
    }
}
