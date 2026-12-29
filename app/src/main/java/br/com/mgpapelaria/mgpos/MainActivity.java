package br.com.mgpapelaria.mgpos;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.IBinder;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String TAG = "MGpos";
    private static final int LARGURA = 384;

    private TextView log;
    private IBinder servico;
    private FtPrinter impressora;

    private final ServiceConnection conexao = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            servico = binder;
            try {
                escreve("serviço conectado, versão " + FtPrinter.versao(binder));
                impressora = FtPrinter.doServico(binder);
                escreve("impressora ok");
            } catch (Exception e) {
                escreve("falha: " + e);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            servico = null;
            impressora = null;
            escreve("serviço desconectado");
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout tela = new LinearLayout(this);
        tela.setOrientation(LinearLayout.VERTICAL);
        tela.setPadding(32, 32, 32, 32);

        Button status = new Button(this);
        status.setText("Status da impressora");
        status.setOnClickListener(v -> status());
        tela.addView(status);

        Button imprimir = new Button(this);
        imprimir.setText("Imprimir senha de teste");
        imprimir.setOnClickListener(v -> imprimir());
        tela.addView(imprimir);

        log = new TextView(this);
        log.setTextSize(14);
        ScrollView rolagem = new ScrollView(this);
        rolagem.addView(log);
        tela.addView(rolagem, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(tela);

        Intent intent = new Intent(FtPrinter.ACAO).setPackage(FtPrinter.PACOTE);
        boolean ok = bindService(intent, conexao, BIND_AUTO_CREATE);
        escreve("bindService: " + ok);
    }

    @Override
    protected void onDestroy() {
        if (servico != null) unbindService(conexao);
        super.onDestroy();
    }

    private void escreve(String texto) {
        Log.i(TAG, texto);
        runOnUiThread(() -> log.append(texto + "\n"));
    }

    private void status() {
        if (impressora == null) {
            escreve("sem impressora");
            return;
        }
        try {
            escreve("abrir: " + impressora.abrir());
            escreve("status: " + impressora.status());
        } catch (Exception e) {
            escreve("falha: " + e);
        }
    }

    private void imprimir() {
        if (impressora == null) {
            escreve("sem impressora");
            return;
        }
        try {
            long t0 = System.currentTimeMillis();
            escreve("abrir: " + impressora.abrir());
            escreve("nova página: " + impressora.novaPagina());
            escreve("alinhar: " + impressora.alinhar(FtPrinter.ALINHA_CENTRO));
            Bitmap senha = desenhaSenha("N123", "Normal", "https://loja.mgpapelaria.com.br/copias/atendimento/teste");
            escreve("imagem " + senha.getWidth() + "x" + senha.getHeight() + ": " + impressora.imagem(senha));
            impressora.imprimir(new FtPrinter.Retorno() {
                @Override
                public void ok() {
                    escreve("impresso em " + (System.currentTimeMillis() - t0) + " ms");
                    fechar();
                }

                @Override
                public void erro(int codigo) {
                    escreve("erro na impressão: " + codigo);
                    fechar();
                }
            });
        } catch (Exception e) {
            escreve("falha: " + e);
        }
    }

    private void fechar() {
        try {
            escreve("fechar: " + impressora.fechar());
        } catch (Exception e) {
            escreve("falha ao fechar: " + e);
        }
    }

    /** O papel da senha: 384 pontos de largura (48 mm), em preto e branco. */
    private Bitmap desenhaSenha(String numero, String fila, String url) throws Exception {
        int qr = 280;
        int altura = 900;
        Bitmap b = Bitmap.createBitmap(LARGURA, altura, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Color.WHITE);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.BLACK);
        p.setTextAlign(Paint.Align.CENTER);
        int y = 0;

        p.setTextSize(28);
        p.setTypeface(Typeface.DEFAULT);
        y += 34;
        c.drawText("Sua senha", LARGURA / 2f, y, p);

        p.setTextSize(130);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        y += 130;
        c.drawText(numero, LARGURA / 2f, y, p);

        p.setTextSize(40);
        y += 56;
        c.drawText(fila, LARGURA / 2f, y, p);

        y += 16;
        Map<EncodeHintType, Object> dicas = new HashMap<>();
        dicas.put(EncodeHintType.MARGIN, 0);
        BitMatrix m = new QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, qr, qr, dicas);
        int x0 = (LARGURA - qr) / 2;
        for (int yy = 0; yy < qr; yy++) {
            for (int xx = 0; xx < qr; xx++) {
                if (m.get(xx, yy)) b.setPixel(x0 + xx, y + yy, Color.BLACK);
            }
        }
        y += qr + 16;

        TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(Color.BLACK);
        tp.setTextSize(24);
        String aviso = "Leia o QR com a câmera do celular para acompanhar a sua vez.";
        StaticLayout texto = StaticLayout.Builder
                .obtain(aviso, 0, aviso.length(), tp, LARGURA - 16)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build();
        c.save();
        c.translate(8, y);
        texto.draw(c);
        c.restore();
        y += texto.getHeight() + 12;

        p.setTextSize(22);
        p.setTypeface(Typeface.DEFAULT);
        y += 24;
        String agora = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", new Locale("pt", "BR")).format(new Date());
        c.drawText("MG Papelaria - " + agora, LARGURA / 2f, y, p);

        // espaço em branco para o papel passar da serrilha
        y += 120;
        return Bitmap.createBitmap(b, 0, 0, LARGURA, Math.min(y, altura));
    }
}
