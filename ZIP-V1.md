# SpotifyFolders.zip · formatos v1 e v2

O ZIP contém `manifest.json` em UTF-8 na raiz e um arquivo WebP quadrado de até 512 × 512 por entrada. Use caminhos com barras ASCII. O nome da pasta é opcional e serve para apresentação no editor.

```json
{
  "schemaVersion": 1,
  "idScope": "spotify-android-folder-uri-sha256",
  "entries": [
    {
      "folderId": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
      "name": "Instrumental",
      "cover": "covers/0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef.webp"
    }
  ]
}
```

Cada chave é o SHA-256, em hexadecimal minúsculo, da URI de pasta do Spotify em UTF-8. A parte hexadecimal de 16 caracteres é normalizada para minúsculo. O restante da URI, incluindo o escopo da conta, conserva a grafia original. O ZIP omite as URIs brutas, nomes de conta, IDs de playlists filhas e dados de reprodução. O nome informativo pode ser removido antes de compartilhar um backup.

A importação faz o merge por chave. Um conflito de chave exata recebe a imagem importada. Entradas com chave ainda desconhecida ficam pendentes até o Spotify apresentar a mesma URI ou até uma associação manual no editor. A associação explícita consome a entrada pendente ao salvar. Nomes iguais jamais provocam correspondência automática. A portabilidade fora do Android depende de a outra plataforma expor a mesma URI ou oferecer um mapeamento explícito.

O limite é de 50 MiB no ZIP, 45 MiB de imagens expandidas, 256 capas, 1.200 KiB por capa e 512 KiB para o manifesto. A leitura valida o diretório central, nomes, tipos de entrada, tamanhos, CRC e conteúdo de todas as imagens antes do merge em uma transação SQLite. ZIPs com links, arquivos extra, entradas ou chaves duplicadas e caminhos fora do formato são rejeitados. O conteúdo é lido em memória com limites e permanece fora da biblioteca de mídia do Spotify.

Quando o backup tem fundos configurados, use `schemaVersion: 2` e inclua `backgrounds` na raiz ao lado de `entries`. Cada objeto em `backgrounds` contém `folderId` e `background`. A chave tem o mesmo formato das capas. O valor pode ser `auto`, `stock` ou uma cor `#RRGGBB` em maiúsculas. A paleta é gravada pelo HEX. Um fundo pode existir sem capa. São aceitos até 256 fundos, com uma preferência por chave.

Android e desktop aceitam as duas versões. Cada campo presente substitui o valor local para a mesma pasta. A ausência de um campo no backup preserva a preferência local. Sem uma preferência explícita, o gradiente é automático pela capa. Sem uma capa para calcular o gradiente automático, vale o fundo do Spotify.
