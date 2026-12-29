# MGpos

App Android da MG Papelaria para o **Gertec TSG810** (TS-G810), o PDA com impressora térmica
embutida. O primeiro uso é o totem de senhas do xerox (TASK-332 do MGspa): as mesmas telas do
`/totem` do Negócios, falando com a mesma API, e a senha saindo direto na impressora do aparelho,
sem a janela de impressão do Android.

Java puro, sem AndroidX. Android 11 (minSdk 30).

Por enquanto o app é só a tela de teste da impressora: conecta no serviço e imprime uma senha de
exemplo (número, fila, QR e hora). As telas do totem vêm em seguida.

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
  -e HOME=/gh/home -e GRADLE_USER_HOME=/gh -e ANDROID_HOME=/sdk \
  -v /opt/www/MGpos:/proj -w /proj \
  gradle:8.10-jdk17 gradle assembleDebug
```

O APK sai em `app/build/outputs/apk/debug/app-debug.apk`.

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
adb logcat -s MGpos
```

O `adb` vem do [platform-tools](https://developer.android.com/tools/releases/platform-tools)
do Google.
