# Progresso

## M0 e M1 · 30 de novembro de 2026

- Spicetify Android v1.3.0 (`b2e5f01`, GPL-3.0) declara Spotify 9.2.4.2644 ARM64. O patch deste repositório tem alvo experimental próprio para 9.2.2.2593, código 148653799. O bundle do Spicetify não é necessário.
- O Galaxy conectado respondeu como `SM-S931B`, Android 17, ARM64. O Spotify do aparelho usa base e splits ARM64, inglês e xxhdpi. O `apksigner` verificou a assinatura Spotify de todos os quatro APKs. O APK universal da mesma versão também passou nessa verificação. Dois dos 16 DEX do base diferem do universal, portanto as variantes exigem verificações separadas.
- A URI completa da pasta é obtida do mesmo objeto que alimenta o item da biblioteca. A versão estudada distingue a pasta com o URI `spotify:user:…:folder:…`. A estabilidade após renomear ou mover precisa de teste com pastas reais.
- O recurso local `ic_eis_folder` ocorre uma vez no caminho que mapeia a imagem da pasta. O protótipo substitui a URI de imagem nesse ponto para uma pasta por processo. A partição por tipo e a presença da URI original foram conferidas estaticamente.
- O bundle da prova de conceito, commit `cb5fdc8`, foi compilado e aplicado com Morphe Desktop 2.5.0 ao APK universal oficial, em modo unsigned. O Desktop rejeitou o alvo Java 21. O alvo 17 resolveu a compatibilidade, e a checagem de URI passou ao restringir o getter à leitura que alimenta o identificador do item.
- O build Gradle padrão do upstream não resolveu `app.morphe.patches:1.3.4` sem credenciais de GitHub Packages. O bundle JVM local compila com JDK 21, o Kotlin do Gradle 9.7.1 e o SDK Android. Nenhuma medição de franquia disponível.
- O APK unsigned serve a inspeção local. Renderização no telefone, persistência e integração com o serviço ainda estão pendentes.

## M2 a M4 · candidato local

- A capa é armazenada por chave de pasta, em SQLite privado, e o mapper usa a URI da imagem local quando a pasta tem capa. Os consumidores identificados leem a mesma propriedade de imagem em mais de uma apresentação da biblioteca. Se o Spotify remontar a lista ou grade por outro caminho ou recusar `file://`, o teste visual pode exigir um ajuste no renderer.
- O menu nativo usa callbacks de telemetria ao montar as ações. O botão contextual `Customize folder` foi mantido separado, acionado quando o menu da pasta é montado. Sua posição, tempo de exibição e fechamento junto com o menu exigem validação física. A atualização da capa depende de o Spotify remontar o modelo da biblioteca.
- O picker local, recorte, preview, restauração, merge de ZIP em transação e associação explícita de pendências estão implementados. A seleção cancelada e a restauração ainda precisam passar pelo fluxo Android.
- O teste Java do ZIP e da identidade passou no commit `06eb9d4`. Foram conferidos round-trip, duas pastas homônimas, escopo de conta e 12 casos de rejeição. O host usa um validador sintético. Decodificação e orientação de imagens, transações SQLite reais e seletor de documentos ficam para o Android.
- O build com JDK 21, Kotlin 2.4.0 e SDK 37 passou. Morphe 2.5.0 aplicou a integração ao APK universal e depois gerou o candidato final unsigned a partir dos quatro splits oficiais do aparelho. A inspeção do universal confirmou o pacote, a versão, as ABIs de entrada, as permissões, a Activity não exportada e três chamadas novas nos pontos esperados.
- O candidato final ARM64 preservou pacote, versão e permissões, e passou em `zipalign -c -P 16 4`. As três chamadas e a Activity privada também foram verificadas nesse candidato. Na fusão padrão dos splits, o Morphe removeu cinco entradas de metadados de distribuição e source stamp do Google Play. Isso não comprova aceitação pelo Android nem pelo Spotify. O SHA-256 da saída final unsigned foi `27d03b7d9a4a9b95980d143f7c0506de8765f8b3f1c50bec3037e3ddaff1e0e0`.
- A entrega usa Morphe Desktop. O bundle Android para Morphe Manager e o APK assinado para instalação seguem pendentes. A pedido do usuário, o teste físico foi adiado. Reprodução, login, Premium, histórico, downloads, Connect e Wrapped permanecem sem validação.

## Refinamento da interface e atualização

- Editor com preview quadrado, ações principais separadas das opções de backup, rodapé fixo, feedback de operações e confirmação para descartar uma edição. A tela remonta o layout em rotação, mantendo a edição durante operações do seletor.
- O botão contextual acompanha a apresentação e o fechamento do modelo de menu do Spotify. O patch preserva os callbacks originais e deixa o menu principal intacto.
- Salvar, restaurar e importar reapresentam a última resposta da biblioteca ao mapeador visual. O teste de RxJava confirmou a reapresentação, uma inscrição na origem, encerramento, erro sem duplicação e desligamento ao sair. O teste de ZIP passou novamente.
- Três testes do editor passaram no Robolectric com Android 15 e renderização nativa. Foram exercitados o cancelamento do seletor, o menu de backup, a confirmação de descarte, o recorte de PNG, a rotação EXIF de JPEG, o WebP salvo, a reabertura do SQLite, a restauração, a exportação e importação e a rejeição de um ZIP inválido. A verificação de 292 dp revelou redução da área de toque do rodapé. O ajuste deixou a região central rolável, manteve as ações com pelo menos 48 dp e trouxe o botão de backup para o cabeçalho. A captura final foi revisada.
- O Morphe aplicou os cinco pontos de integração aos splits oficiais. Conferi as 12 referências novas à biblioteca Kotlin/RxJava no DEX stock, as permissões, a Activity privada e o alinhamento de 16 KiB. A versão refinada unsigned tem SHA-256 `feb70151e5aa0383c132e41c0fc9bd6e0fc3dd77e4dfcb6173276d3ad721a5fc`.
- O cliente Spotify continua sem teste físico. Menus do cliente, renderização real em lista e grade, renomeação e operação do serviço continuam exigindo teste em aparelho.

## Instalação de teste · 30 de novembro de 2026

- O candidato do commit `8801cb6` foi assinado com uma chave de teste local dedicada. O APK assinado, SHA-256 `7362f6dfb77d9986b51682cc0421313a652ea1dfd308cc462075043ca91f2315`, passou na verificação das assinaturas v2/v3 e no alinhamento de 16 KiB. A chave e o APK ficam fora do Git.
- O usuário removeu o app oficial manualmente. A instalação ADB no `SM-S931B` retornou sucesso, e o SHA-256 do APK instalado conferiu com o candidato. O Android abriu a atividade principal do Spotify em inicialização a frio.
- O usuário confirmou que entrou manualmente na conta e abriu `Your Library`. O menu, a renderização das capas e as funções da conta seguem em teste.
- O primeiro teste físico mostrou apenas as ações nativas da pasta. O Spotify recria o modelo do menu, preservando seu cabeçalho. A primeira atualização passou a reconhecer esse cabeçalho pela identidade do objeto. O registro confirmou que o callback de apresentação também foi executado no aparelho. Mesmo assim, o botão não apareceu.
- Com o menu aberto, a inspeção encontrou uma janela `APPLICATION` do Spotify em tela inteira acima da `BASE_APPLICATION`. A revisão seguinte move o botão da janela principal para a janela focada do menu, usando as APIs públicas de janela do Android.
- A revisão que também corrigiu o callback de fechamento mostrou o botão e abriu o editor no aparelho. O usuário selecionou e salvou uma imagem que reaparece no editor. A renderização da capa em `Your Library` continua pendente. Trabalho pausado com handoff local.

## Renderização na biblioteca · revisão em teste

- A imagem salva continuou aparecendo no editor e o ícone da biblioteca permaneceu cinza ao voltar à aba, alternar lista e grade e reiniciar o Spotify.
- A revisão seguinte também usa a capa local ao montar o modelo de imagem do caminho alternativo da biblioteca. O ícone nativo continua sendo a imagem de reserva sem capa personalizada.
- Cinco testes do editor passaram no Robolectric, incluindo a leitura do WebP local da pasta salva e a seleção da imagem padrão em outra pasta. O Morphe aplicou a revisão aos splits do aparelho e as 12 referências Kotlin/RxJava passaram na inspeção.
- A atualização via ADB retornou sucesso e o Spotify abriu a atividade principal. O SHA-256 instalado é `3e4fe9eb33d905d336186b34932da834b533bed31e1589c22c39ed73a63fcd3d`. O usuário confirmou que a capa aparece após sair e voltar à biblioteca. A atualização imediata segue pendente.

## Aparência das pastas no Android · 1 de dezembro de 2026

- O editor permite definir um fundo separado da capa. A escolha pode ser automática pela imagem, por uma das cinco cores da paleta, por HEX de seis dígitos ou pelo padrão do Spotify. A migração SQLite conserva as capas existentes. Os fundos são locais e o ZIP v1 continua levando somente as capas.
- A alteração de aparência avisa a composição Android e atualiza os componentes nativos que já estão exibindo a pasta. O fundo é aplicado na tela da pasta aberta. Sem fundo personalizado, a tela usa a aparência original.
- Sete testes Robolectric passaram, incluindo migração, restauração do fundo original, leitura da capa atualizada sobre o mesmo modelo, isolamento entre pastas e round-trip ZIP. O teste Java do disparo e descarte da assinatura Rx também passou.
- O Morphe aplicou o patch aos quatro splits originais do aparelho. A saída passou no alinhamento de 16 KiB, na inspeção das 14 leituras de arte e das quatro ligações novas e na checagem das 12 referências Kotlin/RxJava. O SHA-256 unsigned é `aa114a68a1149bcdf2df0c051a53018844100e26856775416ada473aad5cef6d`. A renderização, a atualização imediata e as funções da conta continuam pendentes de validação no Spotify instalado.
- O candidato foi instalado no `SM-S931B` com a assinatura de teste existente. O usuário confirmou a atualização imediata da capa e encerrou a validação dessa função. O menu de fundos abriu, mas nenhuma opção apareceu na pasta. A revisão seguinte integra também a segunda fábrica nativa da tela de pasta, que usa o mesmo Scaffold.
- O usuário confirmou todos os modos de fundo após a ligação das duas fábricas e a conversão da rota interna para a URI canônica no commit `6bc2c87`.

## Fundos no Windows e backup entre plataformas

- O modo automático é o padrão nas duas plataformas. O fundo fica vinculado à pasta aberta. A extensão do Windows preserva o controle Play acima da capa.
- O ZIP v2 atravessou Android → Windows → Android com uma imagem, HEX, modo automático e fundo padrão do Spotify. O leitor do Windows também abriu o ZIP v1 e rejeitou CRC divergente. Os sete testes Android passaram com importação e exportação v2.
- No Edge, importação e edição atualizaram o fundo, outra pasta conservou seu fundo, e o botão Play ficou acima da capa. O usuário confirmou a troca na biblioteca real do Windows, o botão Play e a importação e exportação entre dispositivos.
- O editor Windows foi ajustado ao espaço interno do modal. A simulação de uma janela de 524 px passou sem rolagem horizontal e com o botão Salvar visível. O editor Android mostra a prévia do fundo ao redor da capa, inclui amostras na paleta e aproxima o atalho da folha de ações. Os sete testes Android passaram com o novo seletor.
