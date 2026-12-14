# VtuberDroid Opt — Alpha 0.1

> Um experimento para levar avatares Live2D e rastreamento facial a celulares Android modestos e antigos.

**Alpha 0.1 é uma versão experimental.** O objetivo do projeto é investigar como executar um avatar Live2D com rastreamento facial local, tentando manter baixo consumo de memória e processamento. A meta de projeto é alcançar celulares com **2 GB de RAM e processador quad-core**, usando Android 9 como primeira base de compatibilidade. Essa meta ainda precisa ser medida e validada em aparelhos reais; não é uma garantia de desempenho.

O aplicativo foi desenvolvido com auxílio de **VibeCode**, conforme declarado pelo autor do projeto.

## Compatibilidade nesta Alpha

- **Android 9 (API 28) ou superior:** mínimo configurado no Gradle desta versão.
- **Arquitetura:** somente `arm64-v8a` está incluída no APK.
- **Gráficos:** o motor solicita o backend OpenGL ES (GL) do wgpu. Vulkan não é usado como alternativa nesta versão.
- **Android 5 a 8.1:** ainda não suportado. Há interesse em otimizar e adaptar o projeto para esses sistemas no futuro, inclusive para tablets antigos que hoje têm pouca utilidade. Isso exigirá trabalho de compatibilidade no rastreamento, bibliotecas nativas e renderização; não basta alterar o número de versão mínima.
- **2 GB de RAM / quad-core:** objetivo de otimização, não requisito mínimo comprovado nem resultado de benchmark.

## Como o aplicativo está organizado

O código está dividido em duas partes principais:

1. **Aplicativo Android (Java):** interface, permissões, seleção de modelos, serviço de overlay, Camera2, captura de áudio, configurações, diagnósticos e integração de entrada opcional.
2. **Motor nativo (Rust + C++/JNI):** carregamento e animação do modelo Live2D compatível, renderização OpenGL ES e aplicação dos parâmetros recebidos do FaceTrack.

O fluxo detalhado, as dependências e as limitações estão em [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md). Notas de engenharia e diagnóstico estão em [docs/ENGINEERING_NOTES.md](docs/ENGINEERING_NOTES.md).

## De onde vêm os sistemas

### FaceTrack

O rastreamento facial é baseado em **MediaPipe Tasks Vision — Face Landmarker**, biblioteca publicada pelo Google. O Gradle baixa o modelo oficial Face Landmarker do armazenamento do Google durante o pré-build e verifica tamanho e SHA-256 antes de incluí-lo no pacote. A inferência acontece no próprio aparelho; o código do aplicativo não envia o vídeo para um servidor.

O Face Landmarker fornece uma malha facial de 478 pontos, coeficientes de blendshape e uma matriz de transformação facial. O VtuberDroid usa esses resultados para estimar movimentos da cabeça, olhos, olhar, boca e expressões e encaminhar valores ao motor Live2D. O modelo de face não retorna emoções semânticas prontas: o aplicativo mapeia sinais faciais para parâmetros Cubism conhecidos. O resultado depende dos parâmetros que cada avatar realmente possui.

### Motor Live2D

O motor atual utiliza **Mocari**, projeto Rust de código aberto, fixado no repositório em um commit específico e declarado como MIT no próprio projeto. A integração trabalha com pacotes Cubism 3 ou mais recentes no formato `.model3.json` + `.moc3`; o formato legado Cubism 2 (`model.json`/`.moc`) não é suportado. O Mocari carrega geometria, texturas, motions, expressions, física e opacidade de partes quando esses recursos existem. Isso **não é o SDK oficial Cubism da Live2D**; é uma implementação de terceiros compatível com arquivos/modelos Cubism.

A renderização passa pelo **wgpu 30**, configurado explicitamente com o backend GL. O C++ faz a ponte JNI entre o serviço Android e a biblioteca Rust. A superfície do avatar é uma `SurfaceView` transparente dentro de uma janela de overlay do Android.

### Shizuku / olhar por toque

Há código de integração opcional com Shizuku e um serviço auxiliar que tenta ler eventos de toque via ADB. Essa parte **não deve ser considerada pronta ou estável**: a integração precisa ser refeita, revisada e testada em aparelhos diferentes antes de ser anunciada como suporte funcional. O recurso é opcional e não é necessário para o FaceTrack pela câmera.

## Recursos presentes no código da Alpha

- Avatar flutuante usando permissão de exibição sobre outros aplicativos.
- Biblioteca de modelos que procura arquivos `.model3.json` e mantém os arquivos referenciados em suas pastas relativas.
- Seleção de modelo, movimentos e expressões disponíveis no modelo; variantes `.exp3.json`; e controle de visibilidade de partes Cubism via opacidade quando o modelo declara IDs de partes em `DisplayInfo` (`.cdi3.json`).
- Captura de câmera com Camera2 e seleção frontal/traseira; a entrada efetiva do FaceTrack é limitada a 640×480 para evitar custo sem ganho de inferência em 720p/1080p/2K/4K.
- FaceTrack local com MediaPipe Face Landmarker.
- Lip sync por nível RMS capturado pelo microfone; depende de permissões e dos parâmetros de boca do avatar.
- Configurações independentes para FPS de câmera, renderizador e física, além de resolução limitada de entrada, sensibilidade e suavização; o renderizador reduz metas acima de 30 FPS para 30 quando identifica sobrecarga CPU sustentada.
- Limites configuráveis de tamanho e orçamento de memória das texturas.
- Diagnóstico visual do FaceTrack e exportação de logs.

A presença de um recurso no código não significa que ele esteja validado em todos os modelos ou aparelhos. Esta é uma Alpha para testes.

## Instalar e testar

O projeto compila um APK de depuração para `arm64-v8a`. O fluxo do GitHub Actions é definido em `.github/workflows/android-build.yml`; após uma execução bem-sucedida, baixe o artefato `VtuberDroid-Opt-debug`.

Para testar:
1. Instale em Android 9 ou superior com arquitetura arm64-v8a.
2. Conceda apenas as permissões necessárias (armazenamento/modelos, câmera, microfone e sobreposição, conforme os recursos usados).
3. Coloque os modelos licenciados pelo usuário em `/storage/emulated/0/vtuberdroid/`, preservando a estrutura original.
4. Comece com o perfil Desempenho. O FaceTrack nunca processa mais que 640×480; resoluções maiores não aumentam a qualidade da inferência.
5. Ao relatar falhas, use **Salvar diagnóstico / logs** e envie os arquivos gerados.

## Limitações conhecidas e próximos passos

- O alvo de 2 GB de RAM e quad-core ainda precisa de testes e otimizações.
- Android 5.x é uma meta futura; não funciona como compatibilidade prometida nesta Alpha.
- O suporte Shizuku/ADB precisa ser refeito e validado.
- O suporte a modelos Live2D depende dos parâmetros, IDs de partes e recursos de cada modelo. O controle de opacidade só oculta partes realmente separadas no `.moc3`; uma roupa desenhada na mesma malha não pode ser removida por esse controle. Modelos sem `DisplayInfo` podem não oferecer nomes de partes na interface.
- O Face Landmarker calcula a malha completa de 478 pontos; reduzir pontos desenhados na tela de diagnóstico não reduz o custo da inferência.
- A versão empacota apenas arm64-v8a e não inclui backend Vulkan.
- A compilação bem-sucedida comprova que o código compila e o APK é empacotado; não comprova desempenho ou funcionamento em todos os dispositivos.

## Licenças e créditos

- **MediaPipe Tasks Vision / Face Landmarker:** Google; dependência `com.google.mediapipe:tasks-vision:1.2.3` e modelo Face Landmarker oficial baixado no pré-build.
- **Mocari:** projeto de terceiros, repositório [Eatgrapes/Mocari](https://github.com/Eatgrapes/Mocari), commit `5037e7182c66f3717deedc81f0202c759110218c`; a dependência declara MIT.
- **wgpu:** biblioteca Rust usada para a camada gráfica.
- **Shizuku:** integração opcional por meio das dependências oficiais `dev.rikka.shizuku:api` e `provider`; integração ainda não considerada pronta.
- **VibeCode:** ferramenta/fluxo de desenvolvimento utilizado na criação do aplicativo, conforme informado pelo autor.

Consulte as licenças originais das dependências e dos modelos Live2D utilizados. O repositório não inclui modelos de terceiros.
