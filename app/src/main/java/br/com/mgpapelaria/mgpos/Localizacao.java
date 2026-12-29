package br.com.mgpapelaria.mgpos;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.CancellationSignal;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A posição do aparelho, para o cadastro: sem ela não cadastra (a mesma regra do PDV). Espera até
 * 10 s, como o Negócios, e nunca usa posição guardada. Bloqueia: chamar fora da tela, com a
 * permissão já concedida.
 */
public final class Localizacao {
    private static final long ESPERA_MS = 10000;

    private Localizacao() {
    }

    @SuppressLint("MissingPermission") // conferida logo abaixo
    public static Location obter(Context contexto) throws Exception {
        if (contexto.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && contexto.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            throw new Exception("O MGpos não tem permissão de localização.");
        }
        LocationManager lm = contexto.getSystemService(LocationManager.class);
        if (lm == null || !lm.isLocationEnabled()) {
            throw new Exception("A localização do aparelho está desligada. Ligue em Configurações → Localização.");
        }
        String provedor = lm.getAllProviders().contains("fused") ? "fused" : LocationManager.NETWORK_PROVIDER;
        CountDownLatch pronto = new CountDownLatch(1);
        AtomicReference<Location> posicao = new AtomicReference<>();
        CancellationSignal cancelar = new CancellationSignal();
        lm.getCurrentLocation(provedor, cancelar, Executors.newSingleThreadExecutor(), l -> {
            posicao.set(l);
            pronto.countDown();
        });
        if (!pronto.await(ESPERA_MS, TimeUnit.MILLISECONDS)) {
            cancelar.cancel();
            throw new Exception("A localização não respondeu em 10 segundos. Tente de novo.");
        }
        if (posicao.get() == null) {
            throw new Exception("O aparelho não conseguiu a localização. Tente de novo.");
        }
        return posicao.get();
    }
}
