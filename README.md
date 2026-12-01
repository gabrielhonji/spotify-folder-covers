![Ilustração original de uma pasta com capas de playlists](docs/assets/banner.png)

# Spotify Folder Enhancer

Personalize as pastas de playlists da biblioteca do Spotify. Escolha uma capa para cada pasta e dê à tela interna um gradiente automático pela imagem, uma cor da paleta ou um HEX personalizado. Capa e fundo podem ser ajustados separadamente, inclusive para usar o visual padrão do Spotify.

| Plataforma | Instalação | Versão validada |
| --- | --- | --- |
| Windows | [Extensão para Spicetify](desktop/README.md) | Spotify da Microsoft Store 1.3.11.2657 com Spicetify CLI 2.46.7 |
| Android | [Patch para Morphe Desktop](docs/ANDROID.md) | Spotify 9.2.2.2593 ARM64 no Galaxy SM-S931B |

No Windows, clique com o botão direito na pasta e escolha **Personalizar pasta**. No Android, segure a pasta em `Your Library` e abra **Customize folder**. As capas aparecem na lista e na grade. O modo automático é o padrão para o fundo quando há uma capa.

## Demonstração

| Windows | Android |
| --- | --- |
| <img src="docs/assets/desktop-editor.png" alt="Editor de pasta no Windows com prévia, seletor de foto e fundo automático" width="500"> | <img src="docs/assets/android-editor.png" alt="Editor Android com foto sintética e opções de capa e fundo" width="230"> |

Capturas de demonstração da interface do projeto com dados fictícios.

## Leve a personalização com você

Exporte o `SpotifyFolders.zip` e importe-o no outro dispositivo. O ZIP v2 leva capas e fundos associados às pastas da mesma conta. Os clientes também importam o ZIP v1 com capas. A transferência é manual pelo arquivo e os dados ficam no dispositivo. [Formato do backup](ZIP-V1.md)

## Validação e licença

O teste em aparelhos reais cobriu capa, atualização imediata no Android, modos de fundo, botão Play no Windows e troca de backups. Premium, histórico e Wrapped exigem validação própria. [Registro dos testes](PROGRESS.md)

Projeto independente, distribuído sob GPL-3.0. Consulte [LICENSE](LICENSE) e [NOTICE](NOTICE). O projeto fornece a extensão e o bundle do patch. Use sua própria instalação oficial do Spotify.
