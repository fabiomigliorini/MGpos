package br.com.mgpapelaria.mgpos;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;

/**
 * O servidor do MGpos: produção, dev ou um endereço digitado. Só se chega aqui pelas telas em que
 * o aparelho não está autorizado (aguardando ativação, não habilitado, sem fila, sem servidor):
 * com o totem funcionando, o cliente não tem como trocar.
 */
public class ConfigActivity extends Activity {
    private Config config;
    private RadioGroup servidores;
    private EditText endereco;
    private TextView erroEndereco;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_config);
        config = new Config(this);
        servidores = findViewById(R.id.servidores);
        endereco = findViewById(R.id.endereco);
        erroEndereco = findViewById(R.id.erroEndereco);

        String atual = config.servidor();
        if (Config.PRODUCAO.equals(atual)) {
            servidores.check(R.id.servidorProducao);
        } else if (Config.DEV.equals(atual)) {
            servidores.check(R.id.servidorDev);
        } else {
            servidores.check(R.id.servidorPersonalizado);
            endereco.setText(atual);
        }
        mostrarEndereco();
        servidores.setOnCheckedChangeListener((g, id) -> mostrarEndereco());

        findViewById(R.id.cancelar).setOnClickListener(v -> finish());
        findViewById(R.id.salvar).setOnClickListener(v -> salvar());
    }

    private void mostrarEndereco() {
        boolean personalizado = servidores.getCheckedRadioButtonId() == R.id.servidorPersonalizado;
        endereco.setVisibility(personalizado ? View.VISIBLE : View.GONE);
        if (personalizado) endereco.requestFocus();
        erroEndereco.setVisibility(View.GONE);
    }

    private void salvar() {
        int id = servidores.getCheckedRadioButtonId();
        String servidor;
        if (id == R.id.servidorProducao) {
            servidor = Config.PRODUCAO;
        } else if (id == R.id.servidorDev) {
            servidor = Config.DEV;
        } else {
            servidor = Config.normaliza(endereco.getText().toString());
            if (servidor.isEmpty() || android.net.Uri.parse(servidor).getHost() == null) {
                erroEndereco.setText("Digite o endereço do servidor.");
                erroEndereco.setVisibility(View.VISIBLE);
                return;
            }
        }
        config.servidor(servidor);
        setResult(RESULT_OK);
        finish();
    }
}
