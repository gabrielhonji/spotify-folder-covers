# Capas no Spotify para Windows

Esta extensão para Spicetify importa e exporta os [backups ZIP](../ZIP-V1.md) do Android. As imagens e preferências ficam no IndexedDB local. Um ZIP substitui apenas os campos que contém, para pastas cuja chave coincide. A extensão usa a URI completa das pastas para aplicar o mesmo SHA-256 do Android. Entradas sem correspondência ficam armazenadas e aparecem quando a mesma URI surgir na biblioteca.

Clique com o botão direito na pasta e selecione **Personalizar pasta**. Escolha um JPG, PNG ou WebP e confira o recorte central. Em **Fundo da pasta**, use o gradiente automático pela capa, uma cor da paleta, HEX ou o padrão do Spotify. Clique em **Salvar**.

No menu do perfil, use **Importar capas de pastas** para selecionar um ZIP do Android. Para fazer o caminho inverso, use **Exportar personalização de pastas** e importe o arquivo pelo editor do celular.

## Carregar a extensão

Instale o [Spicetify CLI](https://spicetify.app/docs/getting-started) de uma versão compatível com o seu Spotify. O CLI é gratuito, de código aberto e licenciado sob LGPL 2.1. A distribuição da Microsoft Store pode exigir a inicialização pelo Spicetify sempre que o cliente for fechado. Consulte a [matriz da release](https://github.com/spicetify/cli/releases/tag/v2.46.7).

Baixe `folder-covers.js` na [release](https://github.com/gabrielhonji/spotify-folder-covers/releases/latest) e abra o PowerShell na pasta onde salvou o arquivo. Se estiver usando o código clonado, execute na pasta `desktop`.

```powershell
$config = Split-Path -Parent (spicetify -c)
$extensions = Join-Path $config 'Extensions'
New-Item -ItemType Directory -Path $extensions -Force | Out-Null
Copy-Item -LiteralPath '.\folder-covers.js' -Destination $extensions
spicetify config extensions folder-covers.js
spicetify backup apply
```

Para atualizar, substitua o arquivo na pasta `Extensions` e rode `spicetify apply`. Para retirar a extensão, use `spicetify config extensions folder-covers.js-` e `spicetify apply`. A restauração completa do cliente usa `spicetify restore`.

O CLI 2.46.7 completou `backup apply` em uma cópia isolada dos recursos do Spotify 1.3.11.2657 para Windows. Essa versão do Spotify está acima da faixa publicada nessa release. No Node, o leitor abriu o ZIP do exportador Java do Android e rejeitou CRC errado, ZIP truncado e dimensão inválida. No Edge, a extensão decodificou WebP, gravou as capas no IndexedDB, exibiu-as em lista e grade simuladas e restaurou o ícone quando um card passou a representar outra pasta.

O usuário importou um ZIP do Android no Spotify para Windows e confirmou a capa na lista e na grade. Também escolheu uma foto pelo editor do PC e confirmou que ela apareceu imediatamente, sem trocar de tela.
