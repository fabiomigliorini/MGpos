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
  Ao ligar, o Wi-Fi sobe depois do app: sem falar com o servidor, o "Tentar de novo" conta 10
  segundos e tenta sozinho, até conseguir.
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

## Instalar no aparelho

No Gertec: Configurações → Sobre o dispositivo → tocar 7 vezes em Número da versão, e depois
Sistema → Opções do desenvolvedor → Depuração USB. Com o cabo no computador:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell cmd package set-home-activity br.com.mgpapelaria.mgpos/.TotemActivity
adb logcat -s MGpos
```

O `set-home-activity` faz do MGpos a tela inicial sem perguntar; sem ele, o Android pergunta na
primeira vez que se aperta o início. Na primeira abertura o app pede a localização para se
cadastrar.

O `adb` vem do [platform-tools](https://developer.android.com/tools/releases/platform-tools)
do Google.
