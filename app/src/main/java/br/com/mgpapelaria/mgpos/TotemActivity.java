package br.com.mgpapelaria.mgpos;

import android.Manifest;
import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.location.Location;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * O totem de senhas do xerox no Gertec (TASK-332): as telas do /totem do Negócios, em pé, com a
 * mesma API. O aparelho se cadastra sozinho (com a localização, como o PDV), nasce inativo e o
 * Administrador ativa e marca como totem no Negócios. A senha sai na impressora do próprio
 * aparelho; o papel não é confirmado ao cliente, então a senha aparece sempre na tela, com o QR.
 */
public class TotemActivity extends Activity {
    private static final String TAG = "MGpos";
    private static final long TEMPO_SENHA = 5000; // quanto tempo a senha fica na tela
    private static final long TEMPO_BUSCA = 30000; // parado nesse tempo, o Vim buscar volta às filas
    private static final long TEMPO_PEDIDO = 15000; // quanto tempo a explicação do pedido fica na tela
    private static final long INTERVALO_QR = 30000; // o código do QR troca a cada minuto
    private static final long INTERVALO_PAPEL = 30000; // de quanto em quanto confere o papel
    private static final long ESPERA_IMPRESSAO = 20000;
    // escuridão da térmica (0 a 6): no 2 o QR ainda lê e a impressão corre ~30% mais que no padrão
    private static final int ESCURIDAO = 2;
    private static final long TEMPO_TENTAR = 10000; // sem falar com o servidor, tenta de novo sozinho nesse tempo
    private static final long TEMPO_ABERTURA = 10000; // ao ligar sem rede, espera o Wi-Fi ou o chip até esse tempo
    private static final long TEMPO_CONFIG = 5000; // segurando o cabeçalho esse tempo, abre o Servidor
    private static final int PEDIR_LOCALIZACAO = 1;
    private static final int CONFIGURAR = 2;

    private final Handler tela = new Handler(Looper.getMainLooper());
    private final ExecutorService rede = Executors.newSingleThreadExecutor();
    private final ExecutorService papel = Executors.newSingleThreadExecutor();

    private Config config;
    private Api api;
    private JSONObject totem;

    private View cabecalho, telaMensagem, telaFilas, telaPedido, telaSenha, telaBusca, telaProntos, carregando;
    private View abertura;
    private View cardPreferencial, cardNormal, cardVimBuscar, cardQrPedido;
    private TextView setor, avisoInternet, avisoPapel, notificacao;
    private ImageView mensagemIcone, qrPedido, senhaQr;
    private TextView mensagemTitulo, mensagemTexto, senhaNumero, senhaFila, senhaConvite;
    private Button mensagemTentar, mensagemServidor, senhaPronto, pedidoVoltar;
    private TextView[] digitoViews;
    private View teclaApagar;
    private LinearLayout listaProntos;

    // o totem funcionando (as filas): só então os avisos aparecem e o Voltar do Android não sai
    private boolean ativo;
    private boolean emitindo, procurando, buscando, senhaNaTela, pedidoNaTela, naAbertura;
    private String digitos = "";
    private int restante, restantePedido, restanteTentar;
    private boolean online = true;
    private volatile Boolean temPapel; // null: ainda não sei
    private volatile FtPrinter impressora;
    private ConnectivityManager.NetworkCallback redeCallback;

    private final Runnable contagem = this::contar;
    private final Runnable fimBusca = () -> fecharBusca(true);
    private final Runnable contagemPedido = this::contarPedido;
    private final Runnable contagemTentar = this::contarTentar;
    private final Runnable fimAbertura = this::fecharAbertura;
    private final Runnable proximoQr = this::atualizarQrPedido;
    private final Runnable proximoPapel = this::conferirPapel;
    private final Runnable esconderNotificacao = () -> notificacao.setVisibility(View.GONE);
    private final Runnable abrirConfig = this::abrirConfig;

    private final ServiceConnection conexaoImpressora = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            papel.execute(() -> {
                try {
                    Log.i(TAG, "serviço de impressão " + FtPrinter.versao(binder));
                    impressora = FtPrinter.doServico(binder);
                } catch (Exception e) {
                    Log.e(TAG, "impressora", e);
                }
            });
            conferirPapel();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            impressora = null;
            Log.w(TAG, "serviço de impressão desconectado");
        }
    };

    // ------------------------------------------------------------------ ciclo de vida

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_totem);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        config = new Config(this);
        api = new Api(this, config);
        ligarViews();

        bindService(new Intent(FtPrinter.ACAO).setPackage(FtPrinter.PACOTE), conexaoImpressora, BIND_AUTO_CREATE);
        acompanharInternet();
        if (online) {
            iniciar();
        } else {
            abrirAbertura();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (senhaNaTela) {
            fecharSenha();
        } else if (buscando) {
            fecharBusca(true);
        } else if (pedidoNaTela) {
            fecharPedido();
        } else if (!ativo) {
            super.onBackPressed();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == CONFIGURAR && resultCode == RESULT_OK) {
            api = new Api(this, config);
            iniciar();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode != PEDIR_LOCALIZACAO) return;
        if (temPermissaoLocalizacao()) {
            cadastrar();
        } else {
            mensagem(R.drawable.ic_gpp_bad, R.color.negative, "Sem permissão de localização",
                    "Sem a localização do aparelho não é possível cadastrar. Toque em Tentar de novo e permita.",
                    true);
        }
    }

    @Override
    protected void onDestroy() {
        tela.removeCallbacksAndMessages(null);
        try {
            unbindService(conexaoImpressora);
        } catch (Exception ignorado) {
            // não chegou a ligar
        }
        if (redeCallback != null) {
            getSystemService(ConnectivityManager.class).unregisterNetworkCallback(redeCallback);
        }
        rede.shutdownNow();
        papel.shutdownNow();
        super.onDestroy();
    }

    private void ligarViews() {
        cabecalho = findViewById(R.id.cabecalho);
        setor = findViewById(R.id.setor);
        avisoInternet = findViewById(R.id.avisoInternet);
        avisoPapel = findViewById(R.id.avisoPapel);
        notificacao = findViewById(R.id.notificacao);
        carregando = findViewById(R.id.carregando);
        abertura = findViewById(R.id.abertura);

        telaMensagem = findViewById(R.id.telaMensagem);
        mensagemIcone = findViewById(R.id.mensagemIcone);
        mensagemTitulo = findViewById(R.id.mensagemTitulo);
        mensagemTexto = findViewById(R.id.mensagemTexto);
        mensagemTentar = findViewById(R.id.mensagemTentar);
        mensagemServidor = findViewById(R.id.mensagemServidor);
        mensagemTentar.setOnClickListener(v -> iniciar());
        mensagemServidor.setOnClickListener(v -> abrirConfig());

        // segurar o cabeçalho 5 s abre o Servidor: o atendente sabe, o cliente não descobre por acaso
        cabecalho.setOnTouchListener((v, e) -> {
            int acao = e.getActionMasked();
            if (acao == MotionEvent.ACTION_DOWN) {
                tela.postDelayed(abrirConfig, TEMPO_CONFIG);
            } else if (acao == MotionEvent.ACTION_UP || acao == MotionEvent.ACTION_CANCEL) {
                tela.removeCallbacks(abrirConfig);
                if (acao == MotionEvent.ACTION_UP) v.performClick();
            }
            return true;
        });

        telaFilas = findViewById(R.id.telaFilas);
        cardPreferencial = findViewById(R.id.cardPreferencial);
        cardNormal = findViewById(R.id.cardNormal);
        cardVimBuscar = findViewById(R.id.cardVimBuscar);
        cardQrPedido = findViewById(R.id.cardQrPedido);
        qrPedido = findViewById(R.id.qrPedido);
        cardPreferencial.setOnClickListener(v -> emitir("preferencial", 0));
        cardNormal.setOnClickListener(v -> emitir("normal", 0));
        cardVimBuscar.setOnClickListener(v -> abrirBusca());
        cardQrPedido.setOnClickListener(v -> abrirPedido());
        telaPedido = findViewById(R.id.telaPedido);
        pedidoVoltar = findViewById(R.id.pedidoVoltar);
        pedidoVoltar.setOnClickListener(v -> fecharPedido());

        telaSenha = findViewById(R.id.telaSenha);
        senhaNumero = findViewById(R.id.senhaNumero);
        senhaFila = findViewById(R.id.senhaFila);
        senhaQr = findViewById(R.id.senhaQr);
        senhaConvite = findViewById(R.id.senhaConvite);
        senhaPronto = findViewById(R.id.senhaPronto);
        senhaPronto.setOnClickListener(v -> fecharSenha());

        telaBusca = findViewById(R.id.telaBusca);
        digitoViews = new TextView[]{
                findViewById(R.id.digito1), findViewById(R.id.digito2),
                findViewById(R.id.digito3), findViewById(R.id.digito4)};
        int[] teclas = {R.id.tecla0, R.id.tecla1, R.id.tecla2, R.id.tecla3, R.id.tecla4,
                R.id.tecla5, R.id.tecla6, R.id.tecla7, R.id.tecla8, R.id.tecla9};
        for (int d = 0; d < teclas.length; d++) {
            String digito = String.valueOf(d);
            findViewById(teclas[d]).setOnClickListener(v -> digitar(digito));
        }
        teclaApagar = findViewById(R.id.teclaApagar);
        teclaApagar.setOnClickListener(v -> apagar());
        findViewById(R.id.teclaVoltar).setOnClickListener(v -> fecharBusca(true));
        findViewById(R.id.semCelular).setOnClickListener(v -> emitir("retirada", 0));

        telaProntos = findViewById(R.id.telaProntos);
        listaProntos = findViewById(R.id.listaProntos);
        findViewById(R.id.digitarDeNovo).setOnClickListener(v -> redigitar());
        findViewById(R.id.meuNaoEsta).setOnClickListener(v -> emitir("retirada", 0));
    }

    // ------------------------------------------------------------------ cadastro e autorização

    /** Do começo: cadastra no servidor escolhido, se ainda não cadastrou, e carrega o totem. */
    private void abrirConfig() {
        pararTentar();
        startActivityForResult(new Intent(this, ConfigActivity.class), CONFIGURAR);
    }

    /**
     * Ao ligar, o app abre antes da rede: o logotipo fica na tela até entrar o Wi-Fi ou o chip, o
     * que vier primeiro, e no máximo TEMPO_ABERTURA. Sem rede até lá, segue para a tela de erro,
     * que tenta de novo sozinha.
     */
    private void abrirAbertura() {
        naAbertura = true;
        abertura.setVisibility(View.VISIBLE);
        getWindow().getInsetsController().hide(WindowInsets.Type.statusBars());
        tela.postDelayed(fimAbertura, TEMPO_ABERTURA);
    }

    private void fecharAbertura() {
        if (!naAbertura) return;
        naAbertura = false;
        tela.removeCallbacks(fimAbertura);
        abertura.setVisibility(View.GONE);
        getWindow().getInsetsController().show(WindowInsets.Type.statusBars());
        iniciar();
    }

    private void iniciar() {
        ativo = false;
        tela.removeCallbacks(contagem);
        tela.removeCallbacks(fimBusca);
        tela.removeCallbacks(contagemPedido);
        tela.removeCallbacks(proximoQr);
        senhaNaTela = false;
        buscando = false;
        pedidoNaTela = false;
        atualizarAvisos();
        if (config.codpdv() == 0) {
            cadastrar();
        } else {
            carregarTotem();
        }
    }

    private boolean temPermissaoLocalizacao() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** O aparelho se cadastra sozinho, com a localização (sem ela não cadastra), e nasce inativo. */
    private void cadastrar() {
        mensagem(R.drawable.ic_confirmation_number, R.color.grey_5, "Cadastrando o aparelho",
                "Buscando a localização…", false);
        if (!temPermissaoLocalizacao()) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, PEDIR_LOCALIZACAO);
            return;
        }
        rede.execute(() -> {
            Location l;
            try {
                l = Localizacao.obter(this);
            } catch (Exception e) {
                naTela(() -> mensagem(R.drawable.ic_gpp_bad, R.color.negative, "Sem a localização do aparelho",
                        e.getMessage(), true));
                return;
            }
            try {
                JSONObject corpo = new JSONObject();
                corpo.put("uuid", config.uuid());
                corpo.put("latitude", l.getLatitude());
                corpo.put("longitude", l.getLongitude());
                corpo.put("precisao", Math.round(l.getAccuracy()));
                corpo.put("desktop", false);
                corpo.put("navegador", "MGpos");
                corpo.put("versaonavegador", BuildConfig.VERSION_NAME);
                corpo.put("plataforma", "Android " + Build.VERSION.RELEASE + " " + Build.MANUFACTURER + " " + Build.MODEL);
                JSONObject r = api.post("v1/pdv/dispositivo", corpo);
                config.codpdv(r.getJSONObject("data").getLong("codpdv"));
                naTela(this::carregarTotem);
            } catch (Api.Erro e) {
                if (e.status == 0) {
                    naTela(() -> semServidor("Não consegui cadastrar o aparelho",
                            e.getMessage() + "\n" + config.servidor()));
                    return;
                }
                naTela(() -> mensagem(R.drawable.ic_wifi_off, R.color.grey_5, "Não consegui cadastrar o aparelho",
                        e.getMessage() + "\n" + config.servidor(), true));
            } catch (Exception e) {
                naTela(() -> mensagem(R.drawable.ic_wifi_off, R.color.grey_5, "Não consegui cadastrar o aparelho",
                        "Resposta inesperada do servidor.\n" + config.servidor(), true));
            }
        });
    }

    private void carregarTotem() {
        mensagem(R.drawable.ic_confirmation_number, R.color.grey_5, "Aguarde", "Falando com o servidor…", false);
        rede.execute(() -> {
            try {
                JSONObject t = api.get("v1/atendimento/totem", null).getJSONObject("data");
                naTela(() -> {
                    totem = t;
                    if (!t.optBoolean("totem")) {
                        mensagem(R.drawable.ic_confirmation_number, R.color.grey_5,
                                "Dispositivo não habilitado como totem de senhas",
                                "Peça ao Administrador para habilitar o dispositivo " + codigo() + " no cadastro dele.",
                                true);
                    } else if (!t.optBoolean("fila")) {
                        mensagem(R.drawable.ic_confirmation_number, R.color.grey_5,
                                "O setor " + texto(t, "setor") + " não tem fila de senhas",
                                "Peça ao Administrador para trocar o setor no cadastro do dispositivo " + codigo() + ".",
                                true);
                    } else {
                        abrirTotem();
                    }
                });
            } catch (Api.Erro e) {
                naTela(() -> {
                    if (e.status == 403) {
                        mensagem(R.drawable.ic_gpp_bad, R.color.negative, "Dispositivo inativo",
                                "Peça ao Administrador para ativar o dispositivo " + codigo() + " no Negócios.", true);
                    } else if (e.status == 0) {
                        semServidor("Não consegui falar com o servidor", e.getMessage() + "\n" + config.servidor());
                    } else {
                        mensagem(R.drawable.ic_wifi_off, R.color.grey_5, "Não consegui falar com o servidor",
                                e.getMessage() + "\n" + config.servidor(), true);
                    }
                });
            } catch (Exception e) {
                naTela(() -> mensagem(R.drawable.ic_wifi_off, R.color.grey_5, "Não consegui falar com o servidor",
                        "Resposta inesperada do servidor.\n" + config.servidor(), true));
            }
        });
    }

    /** O código do dispositivo, como o Negócios mostra (#00000514); o uuid nunca aparece. */
    private String codigo() {
        return String.format(Locale.ROOT, "#%08d", config.codpdv());
    }

    private void abrirTotem() {
        ativo = true;
        setor.setText(texto(totem, "setor").isEmpty() ? codigo() : texto(totem, "setor"));
        mostrarFilas();
        atualizarQrPedido();
        conferirPapel();
    }

    // ------------------------------------------------------------------ telas

    private void mostrar(View visivel) {
        View[] telas = {telaMensagem, telaFilas, telaPedido, telaSenha, telaBusca, telaProntos};
        for (View t : telas) t.setVisibility(t == visivel ? View.VISIBLE : View.GONE);
        cabecalho.setVisibility(visivel == telaFilas ? View.VISIBLE : View.GONE);
        atualizarAvisos();
    }

    /** Aviso de tela inteira; com botões, dá para tentar de novo ou trocar o servidor. */
    private void mensagem(int icone, int cor, String titulo, String texto, boolean comBotoes) {
        ativo = false;
        pararTentar();
        mensagemIcone.setImageResource(icone);
        mensagemIcone.setImageTintList(getColorStateList(cor));
        mensagemTitulo.setText(titulo);
        mensagemTexto.setText(texto);
        mensagemTentar.setVisibility(comBotoes ? View.VISIBLE : View.GONE);
        mensagemServidor.setVisibility(comBotoes ? View.VISIBLE : View.GONE);
        mostrar(telaMensagem);
    }

    /**
     * Sem falar com o servidor (ao ligar o aparelho, o Wi-Fi ainda está subindo): tenta de novo
     * sozinho, contando no botão, até conseguir.
     */
    private void semServidor(String titulo, String texto) {
        mensagem(R.drawable.ic_wifi_off, R.color.grey_5, titulo, texto, true);
        restanteTentar = (int) (TEMPO_TENTAR / 1000);
        mensagemTentar.setText("Tentar de novo (" + restanteTentar + ")");
        tela.postDelayed(contagemTentar, 1000);
    }

    private void contarTentar() {
        restanteTentar--;
        if (restanteTentar <= 0) {
            iniciar();
            return;
        }
        mensagemTentar.setText("Tentar de novo (" + restanteTentar + ")");
        tela.postDelayed(contagemTentar, 1000);
    }

    private void pararTentar() {
        tela.removeCallbacks(contagemTentar);
        mensagemTentar.setText("Tentar de novo");
    }

    private void mostrarFilas() {
        mostrar(telaFilas);
    }

    private void atualizarAvisos() {
        avisoInternet.setVisibility(ativo && !online ? View.VISIBLE : View.GONE);
        boolean semPapel = ativo && Boolean.FALSE.equals(temPapel);
        avisoPapel.setVisibility(semPapel ? View.VISIBLE : View.GONE);
        float alfa = semPapel ? 0.55f : 1f;
        cardPreferencial.setAlpha(alfa);
        cardNormal.setAlpha(alfa);
        cardVimBuscar.setAlpha(alfa);
    }

    private void carregando(boolean sim) {
        carregando.setVisibility(sim ? View.VISIBLE : View.GONE);
    }

    private void avisarErro(Api.Erro e, String padrao) {
        // sem resposta da API, a mensagem da tela; com resposta, a da API
        String mensagem = e != null && e.status > 0 ? e.getMessage() : padrao;
        try {
            MediaPlayer som = MediaPlayer.create(this, R.raw.erro);
            if (som != null) {
                som.setOnCompletionListener(MediaPlayer::release);
                som.start();
            }
        } catch (Exception ignorado) {
            // sem som, segue
        }
        notificacao.setText(mensagem);
        notificacao.setVisibility(View.VISIBLE);
        tela.removeCallbacks(esconderNotificacao);
        tela.postDelayed(esconderNotificacao, 6000);
    }

    private void naTela(Runnable r) {
        tela.post(() -> {
            if (!isDestroyed()) r.run();
        });
    }

    // ------------------------------------------------------------------ a senha

    private void emitir(String fila, long codatendimentoorigem) {
        if (emitindo || senhaNaTela) return;
        emitindo = true;
        carregando(true);
        rede.execute(() -> {
            try {
                JSONObject corpo = new JSONObject();
                corpo.put("fila", fila);
                corpo.put("codatendimentoorigem", codatendimentoorigem > 0 ? codatendimentoorigem : JSONObject.NULL);
                JSONObject s = api.post("v1/atendimento/totem/senha", corpo).getJSONObject("data");
                Bitmap qr = Qr.bitmap(s.getString("url"), 340, 1);
                naTela(() -> {
                    emitindo = false;
                    carregando(false);
                    fecharBusca(false);
                    mostrarSenha(s, qr);
                    imprimir(s);
                });
            } catch (Api.Erro e) {
                naTela(() -> {
                    emitindo = false;
                    carregando(false);
                    avisarErro(e, "Não consegui emitir a senha. Chame o atendente.");
                });
            } catch (Exception e) {
                Log.e(TAG, "emitir", e);
                naTela(() -> {
                    emitindo = false;
                    carregando(false);
                    avisarErro(null, "Não consegui emitir a senha. Chame o atendente.");
                });
            }
        });
    }

    private void mostrarSenha(JSONObject s, Bitmap qr) {
        senhaNaTela = true;
        senhaNumero.setText(texto(s, "senha"));
        senhaFila.setText(texto(s, "descricao"));
        senhaQr.setImageBitmap(qr);
        if ("retirada".equals(texto(s, "fila"))) {
            senhaConvite.setText("Leia o QR com a câmera do celular para acompanhar a sua vez");
        } else {
            senhaConvite.setText("Ganhe tempo e desconto: leia o QR com a câmera do celular e adiante seu pedido enquanto espera.");
        }
        restante = (int) (TEMPO_SENHA / 1000);
        senhaPronto.setText("Pronto (" + restante + ")");
        tela.removeCallbacks(contagem);
        tela.postDelayed(contagem, 1000);
        mostrar(telaSenha);
    }

    private void contar() {
        restante--;
        if (restante <= 0) {
            fecharSenha();
            return;
        }
        senhaPronto.setText("Pronto (" + restante + ")");
        tela.postDelayed(contagem, 1000);
    }

    private void fecharSenha() {
        tela.removeCallbacks(contagem);
        senhaNaTela = false;
        senhaQr.setImageBitmap(null);
        if (ativo) mostrarFilas();
    }

    // ------------------------------------------------------------------ o papel

    /** Uma senha por vez: o serviço recusa outra enquanto imprime. */
    private void imprimir(JSONObject s) {
        papel.execute(() -> {
            FtPrinter p = impressora;
            if (p == null) {
                Log.w(TAG, "sem impressora: a senha " + texto(s, "senha") + " ficou só na tela");
                return;
            }
            long t0 = System.currentTimeMillis();
            try {
                FtPrinter.Status st = p.status();
                Log.i(TAG, "antes de imprimir: " + st);
                temPapel = st.papel;
                naTela(this::atualizarAvisos);
                if (Boolean.FALSE.equals(st.papel)) return;

                Bitmap b = PapelSenha.desenhar(texto(totem, "setor"), texto(s, "senha"), texto(s, "fila"),
                        texto(s, "descricao"), texto(s, "url"), texto(s, "emissao"));
                int r = p.abrir();
                if (r != 0) Log.w(TAG, "abrir: " + r);
                p.escuridao(ESCURIDAO);
                p.novaPagina();
                p.alinhar(FtPrinter.ALINHA_CENTRO);
                p.imagem(b);
                CountDownLatch fim = new CountDownLatch(1);
                AtomicInteger erro = new AtomicInteger(0);
                p.imprimir(new FtPrinter.Retorno() {
                    @Override
                    public void ok() {
                        fim.countDown();
                    }

                    @Override
                    public void erro(int codigo) {
                        erro.set(codigo == 0 ? -1 : codigo);
                        fim.countDown();
                    }
                });
                boolean terminou = fim.await(ESPERA_IMPRESSAO, TimeUnit.MILLISECONDS);
                p.fechar();
                if (!terminou || erro.get() != 0) {
                    Log.w(TAG, "a senha " + texto(s, "senha") + " não saiu: erro " + erro.get()
                            + (terminou ? "" : " (sem resposta)"));
                    FtPrinter.Status depois = p.status();
                    Log.i(TAG, "depois do erro: " + depois);
                    temPapel = depois.papel;
                    naTela(this::atualizarAvisos);
                } else {
                    Log.i(TAG, "senha " + texto(s, "senha") + " impressa em " + (System.currentTimeMillis() - t0) + " ms");
                }
            } catch (Exception e) {
                Log.e(TAG, "imprimir", e);
            }
        });
    }

    /** Confere o papel de tempos em tempos, para o aviso sumir quando trocarem a bobina. */
    private void conferirPapel() {
        tela.removeCallbacks(proximoPapel);
        papel.execute(() -> {
            FtPrinter p = impressora;
            if (p == null) return;
            try {
                FtPrinter.Status st = p.status();
                if (!java.util.Objects.equals(temPapel, st.papel)) Log.i(TAG, "papel: " + st);
                temPapel = st.papel;
                naTela(this::atualizarAvisos);
            } catch (Exception e) {
                Log.e(TAG, "status", e);
            }
        });
        if (ativo) tela.postDelayed(proximoPapel, INTERVALO_PAPEL);
    }

    // ------------------------------------------------------------------ o "Vim buscar"

    private void abrirBusca() {
        if (emitindo || senhaNaTela) return;
        digitos = "";
        buscando = true;
        atualizarDigitos();
        mostrar(telaBusca);
        mexeu();
    }

    private void mexeu() {
        tela.removeCallbacks(fimBusca);
        tela.postDelayed(fimBusca, TEMPO_BUSCA);
    }

    private void fecharBusca(boolean voltarAsFilas) {
        tela.removeCallbacks(fimBusca);
        buscando = false;
        digitos = "";
        if (voltarAsFilas && ativo && !senhaNaTela) mostrarFilas();
    }

    private void digitar(String d) {
        mexeu();
        if (procurando || digitos.length() >= 4) return;
        digitos += d;
        atualizarDigitos();
        if (digitos.length() == 4) procurar();
    }

    private void apagar() {
        mexeu();
        if (procurando || digitos.isEmpty()) return;
        digitos = digitos.substring(0, digitos.length() - 1);
        atualizarDigitos();
    }

    private void redigitar() {
        mexeu();
        digitos = "";
        atualizarDigitos();
        mostrar(telaBusca);
    }

    private void atualizarDigitos() {
        for (int i = 0; i < 4; i++) {
            digitoViews[i].setText(i < digitos.length() ? String.valueOf(digitos.charAt(i)) : "");
            digitoViews[i].setBackgroundResource(i == digitos.length() ? R.drawable.digito_ativo : R.drawable.digito);
        }
        teclaApagar.setAlpha(digitos.isEmpty() ? 0.4f : 1f);
    }

    private void procurar() {
        procurando = true;
        carregando(true);
        String celular = digitos;
        rede.execute(() -> {
            try {
                JSONArray lista = api.get("v1/atendimento/totem/prontos", Map.of("celular", celular))
                        .getJSONArray("data");
                naTela(() -> {
                    procurando = false;
                    carregando(false);
                    if (!buscando) return;
                    if (lista.length() == 0) {
                        // nenhum bate: a senha de retirada sai solta e o atendente liga depois
                        emitir("retirada", 0);
                        return;
                    }
                    mostrarProntos(lista);
                    mexeu();
                });
            } catch (Exception e) {
                naTela(() -> {
                    procurando = false;
                    carregando(false);
                    digitos = "";
                    atualizarDigitos();
                    avisarErro(e instanceof Api.Erro ? (Api.Erro) e : null,
                            "Não consegui procurar o seu serviço. Chame o atendente.");
                });
            }
        });
    }

    /** Um card por serviço pronto: o nome abreviado e o valor; tocou, a senha T já sai ligada a ele. */
    private void mostrarProntos(JSONArray lista) {
        listaProntos.removeAllViews();
        float dp = getResources().getDisplayMetrics().density;
        NumberFormat valor = NumberFormat.getNumberInstance(new Locale("pt", "BR"));
        valor.setMinimumFractionDigits(2);
        valor.setMaximumFractionDigits(2);
        for (int i = 0; i < lista.length(); i++) {
            JSONObject p = lista.optJSONObject(i);
            if (p == null) continue;
            long cod = p.optLong("codatendimento");

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setBackgroundResource(R.drawable.card);
            card.setForeground(getDrawable(android.R.drawable.list_selector_background));
            card.setClickable(true);
            card.setPadding((int) (16 * dp), (int) (16 * dp), (int) (16 * dp), (int) (16 * dp));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = (int) (12 * dp);
            card.setLayoutParams(lp);
            card.setOnClickListener(v -> emitir("retirada", cod));

            ImageView icone = new ImageView(this);
            icone.setImageResource(R.drawable.ic_shopping_bag);
            icone.setImageTintList(getColorStateList(R.color.orange_8));
            card.addView(icone, new LinearLayout.LayoutParams((int) (48 * dp), (int) (48 * dp)));

            TextView nome = new TextView(this);
            nome.setText(texto(p, "nome"));
            nome.setTextSize(26);
            nome.setTypeface(nome.getTypeface(), android.graphics.Typeface.BOLD);
            nome.setTextColor(getColor(R.color.grey_10));
            nome.setGravity(Gravity.CENTER);
            card.addView(nome);

            TextView detalhe = new TextView(this);
            detalhe.setGravity(Gravity.CENTER);
            if (!p.isNull("valor")) {
                detalhe.setText("R$ " + valor.format(p.optDouble("valor")));
                detalhe.setTextSize(22);
                detalhe.setTextColor(getColor(R.color.grey_8));
            } else if (p.optBoolean("whatsapp")) {
                detalhe.setText("Pedido pelo WhatsApp");
                detalhe.setTextSize(18);
                detalhe.setTextColor(getColor(R.color.grey_7));
            }
            card.addView(detalhe);

            listaProntos.addView(card);
        }
        mostrar(telaProntos);
    }

    // ------------------------------------------------------------------ o QR do pedido pelo celular

    /** A explicação do pedido pelo celular: os 3 passos e o QR grande, com o Voltar contando. */
    private void abrirPedido() {
        if (emitindo || senhaNaTela) return;
        pedidoNaTela = true;
        restantePedido = (int) (TEMPO_PEDIDO / 1000);
        pedidoVoltar.setText("Voltar (" + restantePedido + ")");
        tela.removeCallbacks(contagemPedido);
        tela.postDelayed(contagemPedido, 1000);
        mostrar(telaPedido);
    }

    private void contarPedido() {
        restantePedido--;
        if (restantePedido <= 0) {
            fecharPedido();
            return;
        }
        pedidoVoltar.setText("Voltar (" + restantePedido + ")");
        tela.postDelayed(contagemPedido, 1000);
    }

    private void fecharPedido() {
        tela.removeCallbacks(contagemPedido);
        if (!pedidoNaTela) return;
        pedidoNaTela = false;
        if (ativo && !senhaNaTela) mostrarFilas();
    }

    private void atualizarQrPedido() {
        tela.removeCallbacks(proximoQr);
        if (!ativo) return;
        rede.execute(() -> {
            Bitmap b = null;
            try {
                String url = api.get("v1/atendimento/totem/qr", null).getJSONObject("data").getString("url");
                b = Qr.bitmap(url, 520, 1);
            } catch (Exception e) {
                // sem servidor o QR some: o código velho não vale mais
                Log.w(TAG, "qr do pedido: " + e.getMessage());
            }
            Bitmap qr = b;
            naTela(() -> {
                qrPedido.setImageBitmap(qr);
                cardQrPedido.setVisibility(qr == null ? View.GONE : View.VISIBLE);
                if (qr == null) fecharPedido();
                if (ativo) tela.postDelayed(proximoQr, INTERVALO_QR);
            });
        });
    }

    // ------------------------------------------------------------------ internet

    private void acompanharInternet() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        online = cm.getActiveNetwork() != null;
        redeCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                naTela(() -> {
                    online = true;
                    atualizarAvisos();
                    fecharAbertura();
                });
            }

            @Override
            public void onLost(Network network) {
                naTela(() -> {
                    online = cm.getActiveNetwork() != null;
                    atualizarAvisos();
                });
            }
        };
        cm.registerDefaultNetworkCallback(redeCallback);
    }

    private static String texto(JSONObject o, String campo) {
        if (o == null || o.isNull(campo)) return "";
        return o.optString(campo, "");
    }
}
