# MGpos

App Android da MG Papelaria para o **Gertec TSG810** (TS-G810), o PDA com impressora térmica
embutida. O primeiro uso é o totem de senhas do xerox (TASK-332 do MGspa): as mesmas telas do
`/totem` do Negócios, falando com a mesma API, e a senha saindo direto na impressora do aparelho,
sem a janela de impressão do Android.

Java puro, sem AndroidX. Android 11 (minSdk 30).

## O totem

- **Sem login.** Na primeira vez o app se cadastra sozinho como dispositivo (`POST
  v1/pdv/dispositivo`, com a localização, como o PDV) e nasce inativo. O Administrador ativa o
  dispositivo no Negócios, marca como totem e põe o setor. Depois disso o app só manda o uuid no
  cabeçalho `X-Pdv`, e o uuid não aparece em tela nenhuma: o aparelho é mostrado pelo código.
- **Servidor.** Produção (`api.mgpapelaria.com.br`, o padrão), Dev (`api-dev.mgpapelaria.com.br`)
  ou um endereço digitado. A tela abre pelo botão "Servidor" das telas de erro ou segurando o
  dedo 5 segundos no nome do setor, no alto da tela das filas. Cada servidor tem o seu cadastro
  do aparelho.
  O certificado do api-dev é próprio da casa e vai fixado no app (`res/raw/mg_dev.pem`), só para
  esse endereço.
- **Tela inicial.** O app se declara tela inicial do Android: abre quando o Gertec liga, o botão
  de início volta para ele e o Android reabre se ele fechar. A tela não apaga enquanto ele está na
  frente. Para voltar à tela do Android: Configurações → Apps → Apps padrão → App de início.
- **Abertura.** Ao ligar, o app abre antes da rede: o logotipo fica na tela até entrar o Wi-Fi ou o
  chip, o que vier primeiro, e no máximo 10 segundos. Sem rede até lá, vai para a tela de erro, e o
  "Tentar de novo" conta 10 segundos e tenta sozinho, até conseguir. A imagem
  (`res/drawable-nodpi/abertura.jpg`) é a splash dos apps do MGspa, só com o Selo como a do loja,
  desenhada pelo `icones/gerar.py` do MGspa na tela de 360x640 pontos em 2x:

  ```bash
  python3 -c "import sys,tempfile; sys.path.insert(0,'/opt/www/MGspa/icones'); import gerar
  with tempfile.TemporaryDirectory() as t: gerar.jpg(gerar.svg(gerar.tela_splash(360,640,gerar.selo_limpo(t),None),720,1280,'0 0 360 640'),'app/src/main/res/drawable-nodpi/abertura.jpg',720,1280,t)"
  ```
- **Papel.** A senha é desenhada no app como imagem de 384 pontos (`PapelSenha.java`), com o
  mesmo layout do papel de 80 mm do MGprint (`senha-termica.blade.php` do MGspa): mudou um, muda
  o outro. O texto sai em negrito (menos a data) e sem suavizar, porque a térmica só tem preto e
  branco e a letra normal pequena sai falhada. O QR tem 4 pontos por
  quadradinho (1,85 cm) e a escuridão é 2 (de 0 a 6), porque o QR grande e escuro fazia a
  impressora engasgar. Imprimir o PDF do backend foi testado e descartado: a letra engorda, o QR
  sai com quadradinhos desiguais e não lê.

## O aparelho

- Gertec TS-G810: Android 11, tela de 720x1280 em pé, NFC, Wi-Fi e 4G, térmica de 58 mm
  (384 pontos de largura, uns 48 mm úteis).
- Por dentro é um **Feitian F100**. A impressora atende pelo serviço que já vem instalado,
  `com.ftpos.apiservice` (ação `com.pos.aidl.remote.service`), e não precisa do kit da Gertec.
- Não há documentação pública dessa interface: os códigos de cada chamada (`IServiceManagerF100`
  e `IPrinterF100`) foram lidos no APK do próprio aparelho e estão em
  `app/src/main/java/br/com/mgpapelaria/mgpos/FtPrinter.java`. Uma atualização de sistema da
  Gertec pode mudá-los.
- A impressão é uma imagem: abrir, começar a página, desenhar o bitmap, imprimir (o serviço avisa
  no fim, ok ou erro) e fechar. O status diz se tem papel e a temperatura da cabeça.

## Compilar

Sem instalar o Android no servidor: o SDK e o cache do Gradle ficam em dois volumes do Docker
(`mg-android-sdk` e `mg-android-gradle`) e a compilação roda num container descartável.

```bash
docker run --rm --user 1000:1000 \
  -v mg-android-sdk:/sdk -v mg-android-gradle:/gh \
  -e GRADLE_USER_HOME=/gh -e ANDROID_USER_HOME=/gh/android -e ANDROID_HOME=/sdk \
  -v /opt/www/MGpos:/proj -w /proj \
  gradle:8.10-jdk17 gradle assembleDebug
```

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`. A chave de assinatura de debug fica no
volume (`ANDROID_USER_HOME`): com uma chave nova a cada build, o aparelho recusa a atualização.

Para montar os volumes numa máquina nova (uma vez só):

```bash
docker volume create mg-android-sdk
docker volume create mg-android-gradle
docker run --rm -v mg-android-sdk:/sdk -v mg-android-gradle:/gh alpine chown 1000:1000 /sdk /gh
docker run --rm --user 1000:1000 -v mg-android-sdk:/sdk -e HOME=/tmp gradle:8.10-jdk17 bash -c '
  cd /sdk &&
  curl -sL -o ct.zip https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip &&
  mkdir -p cmdline-tools && unzip -q ct.zip -d cmdline-tools && mv cmdline-tools/cmdline-tools cmdline-tools/latest && rm ct.zip &&
  yes | cmdline-tools/latest/bin/sdkmanager --sdk_root=/sdk --licenses >/dev/null &&
  cmdline-tools/latest/bin/sdkmanager --sdk_root=/sdk "platforms;android-34" "build-tools;34.0.0"'
```

## Publicar uma versão

O APK que vai para os aparelhos fica nos
[Releases](https://github.com/fabiomigliorini/MGpos/releases) do GitHub, com o nome `MGpos.apk`:
é esse nome que o link de download do "Instalar no aparelho" procura.

1. Em `app/build.gradle`, somar 1 no `versionCode` e mudar o `versionName`.
2. Compilar (comando acima), sempre neste servidor: a chave que assina o APK mora no volume
   `mg-android-gradle`, e um APK assinado com outra chave não atualiza os aparelhos que já têm o
   app. Perder o volume é perder a chave: aí cada aparelho precisa desinstalar e se cadastrar de
   novo.
3. Publicar com o [GitHub CLI](https://cli.github.com/) (`gh`, logado com `gh auth login`):

```bash
cp app/build/outputs/apk/debug/app-debug.apk MGpos.apk
gh release create v1.1 MGpos.apk --title "MGpos 1.1" --notes "o que mudou"
rm MGpos.apk
```

## Instalar no aparelho

Serve para qualquer computador com Ubuntu, sem compilar nada: o APK vem pronto do GitHub. Precisa
do Gertec, de um cabo USB que passe dados (cabo só de carga não serve) e de internet.

**1. No Gertec, uma vez só: ligar a depuração USB.** Configurações (a engrenagem, puxando a
barra de cima para baixo) → Sobre o dispositivo → tocar 7 vezes em Número da versão. Voltar e
entrar em Sistema → Opções do desenvolvedor → ligar Depuração USB.

**2. No Ubuntu, uma vez só: instalar o `adb`.**

```bash
sudo apt update
sudo apt install adb
```

**3. Baixar o app.**

```bash
wget -O MGpos.apk https://github.com/fabiomigliorini/MGpos/releases/latest/download/MGpos.apk
```

**4. Ligar o cabo e conferir.**

```bash
adb devices
```

No Gertec aparece "Permitir depuração USB?": marcar "Sempre permitir deste computador" e tocar em
Permitir. O `adb devices` tem que mostrar uma linha terminando em `device`.

- `unauthorized`: a pergunta não foi aceita. Desbloquear a tela do Gertec, aceitar e rodar de
  novo.
- `no permissions`: o Ubuntu não deixou o usuário usar o USB do aparelho. Uma vez só:

  ```bash
  echo 'SUBSYSTEM=="usb", ATTR{idVendor}=="0e8d", MODE="0666"' | sudo tee /etc/udev/rules.d/51-gertec.rules
  sudo udevadm control --reload-rules
  ```

  e tirar e pôr o cabo de novo.
- Lista vazia: cabo só de carga ou mau contato. Trocar o cabo ou a porta USB.

**5. Instalar.**

```bash
adb install -r MGpos.apk
adb shell cmd package set-home-activity br.com.mgpapelaria.mgpos/.TotemActivity
adb shell locksettings set-disabled true
adb shell cmd uimode night yes
adb shell pm disable-user --user 0 mobi.pulsus
```

Depois, apertar o botão de início do Gertec: abre o MGpos. Na primeira abertura ele pede a
localização (tocar em Permitir) e se cadastra inativo; o Administrador ativa no Negócios, como em
[O totem](#o-totem).

O `set-home-activity` faz do MGpos a tela inicial sem perguntar; sem ele, o Android pergunta na
primeira vez que se aperta o início.

O `locksettings` tira a tela de bloqueio de arrastar: o Gertec liga, e acende depois do botão de
desligar, direto no totem. Só funciona sem senha, PIN ou padrão de bloqueio. Para voltar:
`adb shell locksettings set-disabled false`.

O `uimode night yes` liga o tema escuro do Android, e o MGpos acompanha: fundo azul-marinho, com
as cores do escuro do app loja do MGspa. Para voltar ao claro: `adb shell cmd uimode night no`, ou
Configurações → Tela → Tema escuro.

O `disable-user` desliga o Pulsus, um gerenciador de aparelhos para empresas que vem de fábrica
no Gertec e não usamos. Ligado, ele abre por cima do totem a tela "Dispositivo sendo registrado",
que pede um QR da conta da empresa na Pulsus. Isso acontece quando o aparelho liga, quando entra
ou sai do carregador, quando o Wi-Fi muda, e volta a tentar de tempos em tempos enquanto não se cadastra.
Para religar: `adb shell pm enable mobi.pulsus`. Um reset de fábrica também o traz de volta.

**Atualizar** é repetir os passos 3 e 4 e só o `adb install -r MGpos.apk`: o cadastro e o servidor
escolhido ficam. Não desinstalar o app: desinstalado, o aparelho perde o cadastro e entra como
um dispositivo novo, que o Administrador tem que ativar de novo. Se o install responder
`INSTALL_FAILED_UPDATE_INCOMPATIBLE`, o APK foi compilado em outro computador: use o do GitHub.

Para ver o que o app está fazendo: `adb logcat -s MGpos`. Fora do Ubuntu, o `adb` vem do
[platform-tools](https://developer.android.com/tools/releases/platform-tools) do Google.
