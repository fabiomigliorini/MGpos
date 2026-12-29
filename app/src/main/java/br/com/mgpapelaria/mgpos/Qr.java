package br.com.mgpapelaria.mgpos;

import android.graphics.Bitmap;
import android.graphics.Color;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.google.zxing.qrcode.encoder.ByteMatrix;
import com.google.zxing.qrcode.encoder.Encoder;

import java.util.HashMap;
import java.util.Map;

/** O QR de um endereço, preto no branco, no tamanho pedido em pontos. */
public final class Qr {
    private Qr() {
    }

    public static Bitmap bitmap(String texto, int tamanho, int margem) throws Exception {
        Map<EncodeHintType, Object> dicas = new HashMap<>();
        dicas.put(EncodeHintType.MARGIN, margem);
        BitMatrix m = new QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, tamanho, tamanho, dicas);
        int[] pontos = new int[tamanho * tamanho];
        for (int y = 0; y < tamanho; y++) {
            for (int x = 0; x < tamanho; x++) {
                pontos[y * tamanho + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
            }
        }
        return Bitmap.createBitmap(pontos, tamanho, tamanho, Bitmap.Config.ARGB_8888);
    }

    /**
     * O QR do papel, sem margem: cada quadradinho com 'modulo' pontos inteiros (8 pontos por mm).
     * O endereço da senha dá 37 quadradinhos: com 4 pontos, 1,85 cm (tira-teima de 29/12).
     */
    public static Bitmap papel(String texto, int modulo) throws Exception {
        ByteMatrix m = Encoder.encode(texto, ErrorCorrectionLevel.L).getMatrix();
        int n = m.getWidth();
        int[] pontos = new int[n * modulo * n * modulo];
        for (int y = 0; y < n * modulo; y++) {
            for (int x = 0; x < n * modulo; x++) {
                pontos[y * n * modulo + x] = m.get(x / modulo, y / modulo) == 1 ? Color.BLACK : Color.WHITE;
            }
        }
        return Bitmap.createBitmap(pontos, n * modulo, n * modulo, Bitmap.Config.ARGB_8888);
    }
}
