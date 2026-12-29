package br.com.mgpapelaria.mgpos;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

/**
 * O papel da senha na térmica de 58 mm (384 pontos), primo do papel de 80 mm do MGprint
 * (senha-termica.blade.php): o setor, a senha grande, a fila, o QR que abre a vez dela no celular,
 * o convite para adiantar o pedido (a retirada só acompanha a vez) e a hora.
 */
public final class PapelSenha {
    public static final int LARGURA = 384;
    // a térmica imprime mais fraco nas pontas: o texto fica longe delas
    private static final int MARGEM = 24;
    private static final int LINHA_EM_BRANCO = 28;
    private static final int ENTRELINHA = 8; // o respiro entre as linhas do convite e da frase
    private static final int LETRA = 24;
    private static final Typeface NEGRITO = Typeface.DEFAULT_BOLD;
    private static final Typeface NORMAL = Typeface.DEFAULT;
    // o convite mais pesado que o resto: em maiúsculas, o negrito comum sai fino
    private static final Typeface PRETO = Typeface.create("sans-serif-black", Typeface.NORMAL);

    private PapelSenha() {
    }

    /**
     * @param fila    preferencial, normal ou retirada
     * @param emissao como a API devolve: 2026-12-29 08:30:12
     */
    public static Bitmap desenhar(String setor, String senha, String fila, String descricao, String url,
                                  String emissao) throws Exception {
        Bitmap b = Bitmap.createBitmap(LARGURA, 1200, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.WHITE);
        int y = 4;
        y = linha(c, setor, 34, y, NEGRITO, 0);
        y = linha(c, senha, 112, y + 4, NEGRITO, 0);
        y = linha(c, descricao == null ? "" : descricao.toUpperCase(), 32, y - 4, NEGRITO, 0);

        // o QR menor: a térmica engasga menos (tira-teima de 29/12, TASK-332)
        Bitmap qr = Qr.papel(url, 4);
        c.drawBitmap(qr, (LARGURA - qr.getWidth()) / 2f, y + 14, null);
        // uma linha em branco entre o QR, o convite e a data
        y += 14 + qr.getHeight() + LINHA_EM_BRANCO;

        if ("retirada".equals(fila)) {
            y = linha(c, "Acompanhe sua vez\npelo celular", LETRA, y, NEGRITO, ENTRELINHA);
        } else {
            y = linha(c, "GANHE TEMPO E DESCONTO", LETRA, y, PRETO, 0);
            y = linha(c, "Leia o QR, adiante seu pedido\ne ainda pague menos!", LETRA, y + ENTRELINHA, NEGRITO,
                    ENTRELINHA);
        }
        // a data sem negrito: é o que menos importa no papel
        y = linha(c, dataHora(emissao), LETRA, y + LINHA_EM_BRANCO, NORMAL, 0);

        // espaço em branco para o papel passar da serrilha
        y += 120;
        return Bitmap.createBitmap(b, 0, 0, LARGURA, Math.min(y, b.getHeight()));
    }

    /** Quase tudo em negrito: na térmica, a letra normal pequena sai falhada. */
    private static int linha(Canvas c, String texto, int tamanho, int y, Typeface fonte, int entrelinha) {
        if (texto == null || texto.isEmpty()) return y;
        // sem suavizar: a térmica só tem preto e branco, e a borda cinza da letra some no papel
        TextPaint p = new TextPaint();
        p.setColor(Color.BLACK);
        p.setTextSize(tamanho);
        p.setTypeface(fonte);
        StaticLayout l = StaticLayout.Builder.obtain(texto, 0, texto.length(), p, LARGURA - 2 * MARGEM)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .setLineSpacing(entrelinha, 1f)
                // a frase que não cabe numa linha quebra em linhas do mesmo tamanho
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED)
                .build();
        c.save();
        c.translate(MARGEM, y);
        l.draw(c);
        c.restore();
        return y + l.getHeight();
    }

    /** 2026-12-29 08:30:12 → 29/12/2026 08:30, sem passar por fuso nenhum. */
    static String dataHora(String emissao) {
        if (emissao == null || emissao.length() < 16) return emissao == null ? "" : emissao;
        return emissao.substring(8, 10) + "/" + emissao.substring(5, 7) + "/" + emissao.substring(0, 4)
                + " " + emissao.substring(11, 16);
    }
}
