# Instalação no Android

O patch da primeira versão tem alvo **Spotify Android 9.2.2.2593, código 148653799, ARM64**. A instalação local foi testada em um Galaxy SM-S931B com Android 17. O pacote precisa ser assinado com uma chave sua. [Releases do projeto](https://github.com/gabrielhonji/spotify-folder-covers/releases)

## Aplicar o patch

1. Obtenha sua própria cópia oficial do APK da versão acima e confira a assinatura e a versão pelos comandos abaixo. Se o aparelho usa APKs divididos, coloque `base.apk` e os `split_*.apk` oficiais na raiz de um ZIP com extensão `.apks`.
2. Baixe o arquivo `folder-covers-desktop.mpp` da release ou compile o bundle. Abra o Morphe Desktop 2.5.0, selecione o APK ou APKS e carregue o bundle. Aplique somente `Folder covers`.
3. Use a assinatura local configurada no Morphe Desktop ou assine a saída localmente. Guarde a chave para futuras atualizações. Use um aparelho de teste ou exporte suas capas e confira o impacto da troca de instalação antes de remover o Spotify oficial.

A assinatura local difere da oficial. O Android exige remover a instalação oficial para aceitar o mesmo pacote assinado localmente. Essa remoção apaga os dados e downloads locais do cliente. Para voltar ao oficial, exporte o ZIP pelo editor, remova o app modificado e reinstale pela loja. Se houver uma recusa de integridade, interrompa a instalação.

## Personalizar uma pasta

Em `Your Library`, segure uma pasta de playlists reais e toque em `Customize folder`. Selecione uma imagem JPG, PNG ou WebP e use `Save`. A capa muda na biblioteca ao fechar o editor. `Restore default` restaura o ícone. Em `Folder background`, escolha automático pela capa, uma opção da paleta, um HEX de seis dígitos ou o padrão do Spotify.

Use `Backup options → Export ZIP` ou `Import ZIP` para copiar capas e fundos entre Android e Windows. [Formato do backup](../ZIP-V1.md)

## Build local no Windows

Use PowerShell 7, JDK 21, Android SDK Platform `android-37.0`, Build Tools `37.0.0`, Gradle 9.7.1 e o JAR completo do Morphe Desktop 2.5.0. RxJava e Reactive Streams ficam no classpath de compilação. O patch usa as implementações Kotlin e RxJava presentes no APK alvo. [Morphe Desktop](https://github.com/MorpheApp/morphe-desktop/releases/tag/v2.5.0) · [RxJava 3.1.10](https://repo.maven.apache.org/maven2/io/reactivex/rxjava3/rxjava/3.1.10/) · [Reactive Streams 1.0.4](https://repo.maven.apache.org/maven2/org/reactivestreams/reactive-streams/1.0.4/)

```powershell
$bundle = .\Build.ps1 -Jdk 'C:\dev\jdk-21' -AndroidSdk 'C:\dev\android-sdk' `
    -Gradle 'C:\dev\gradle-9.7.1' -MorpheDesktop 'C:\dev\morphe-desktop-2.5.0-all.jar' `
    -RxJava 'C:\dev\rxjava-3.1.10.jar' -ReactiveStreams 'C:\dev\reactive-streams-1.0.4.jar'
```

O resultado é `build/folder-covers-desktop.mpp`, um bundle de desenvolvimento para o Desktop.

Use um APK stock verificável da versão alvo. Verifique o arquivo com `apksigner verify --print-certs` e `aapt2 dump badging`. O SHA-256 do certificado Spotify observado no APK oficial é `6505b181933344f93893d586e399b94616183f04349cb572a9e81a3335e28ffd`.

```powershell
& 'C:\dev\jdk-21\bin\java.exe' -Xmx4g -jar 'C:\dev\morphe-desktop-2.5.0-all.jar' `
    patch --unsigned --exclusive --validate -p $bundle -e 'Folder covers' `
    --out 'C:\dev\private\spotify-folder-covers-unsigned.apk' 'C:\dev\private\spotify-stock.apk'
```

O APK unsigned gerado é destinado à inspeção local. APKs, backups, chaves e resultados de análise ficam fora do Git.

Para uma instalação stock em splits, verifique cada arquivo. Empacote `base.apk` e todos os `split_*.apk` originais na raiz de um ZIP com extensão `.apks`. Passe esse arquivo como entrada ao mesmo comando. O Morphe Desktop gera um APK combinado. O bundle é um arquivo JVM para Desktop. O fluxo do Morphe Manager exige um bundle Android e fica pendente.

## Testes locais do ZIP e da atualização de capas

Use JDK 21 e o JAR [org.json 20240303](https://repo.maven.apache.org/maven2/org/json/json/20240303/) no classpath. O host usa imagens sintéticas de poucos bytes com um validador de teste. No Android, o patch exige WebP quadrado válido, verificado pelo `ImageDecoder`.

```powershell
$jdk = 'C:\dev\jdk-21'
$json = 'C:\dev\json-20240303.jar'
$rx = 'C:\dev\rxjava-3.1.10.jar;C:\dev\reactive-streams-1.0.4.jar'
New-Item -Path .\build\tests -ItemType Directory -Force | Out-Null
& "$jdk\bin\javac.exe" -encoding UTF-8 -cp "$json;$rx" -d .\build\tests `
    android\CoverKey.java android\CoverArchive.java android\ZipDirectory.java tests\CoverArchiveTest.java `
    android\LibraryRefresh.java tests\LibraryRefreshTest.java
& "$jdk\bin\java.exe" -cp ".\build\tests;$json" app.folderenhancer.android.CoverArchiveTest
& "$jdk\bin\java.exe" -cp ".\build\tests;$rx" app.folderenhancer.android.LibraryRefreshTest
```

## Teste do editor Android

Com JDK 21 e Gradle 9.7.1, rode a suíte Robolectric. Ela usa o editor real com dados sintéticos e produz `tests/ui/build/editor-compact.png` para revisão do layout.

```powershell
& 'C:\dev\gradle-9.7.1\bin\gradle.bat' -p .\tests\ui '-PandroidSdk=C:\dev\android-sdk' test
```
