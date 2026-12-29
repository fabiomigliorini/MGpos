package br.com.mgpapelaria.mgpos;

import android.content.Context;

import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * O api-dev usa um certificado próprio da MG, sem o nome do servidor, que o
 * Android recusa mesmo confiando nele. Só para o api-dev, confia nesse certificado exato
 * (res/raw/mg_dev.pem) e aceita o nome quando o servidor apresenta ele. Os outros servidores
 * (produção, personalizado) passam pela validação normal do Android.
 */
final class Tls {
    private static final String HOST_DEV = "api-dev.mgpapelaria.com.br";
    private static SSLSocketFactory fabrica;
    private static X509Certificate certificado;

    private Tls() {
    }

    static synchronized void configurar(Context contexto, HttpsURLConnection conexao) throws Exception {
        if (!HOST_DEV.equals(conexao.getURL().getHost())) return;
        if (fabrica == null) {
            try (InputStream in = contexto.getResources().openRawResource(R.raw.mg_dev)) {
                certificado = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
            }
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            ks.setCertificateEntry("mg_dev", certificado);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ssl = SSLContext.getInstance("TLS");
            ssl.init(null, tmf.getTrustManagers(), null);
            fabrica = ssl.getSocketFactory();
        }
        conexao.setSSLSocketFactory(fabrica);
        conexao.setHostnameVerifier((host, sessao) -> {
            try {
                Certificate[] cadeia = sessao.getPeerCertificates();
                return HOST_DEV.equals(host) && cadeia.length > 0 && certificado.equals(cadeia[0]);
            } catch (Exception e) {
                return false;
            }
        });
    }
}
