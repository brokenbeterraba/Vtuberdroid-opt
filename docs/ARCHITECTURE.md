# Arquitetura básica — VtuberDroid Opt Alpha 0.1

Este documento descreve a implementação encontrada no código da branch `main`. Ele separa o que está implementado do que ainda é objetivo ou precisa de validação.

## 1. Mapa do repositório

- `app/build.gradle`: versão Android, SDK mínimo/alvo, ABI e dependências Java.
- `app/src/main/AndroidManifest.xml`: permissões, atividades, provider Shizuku e serviço de overlay.
- `app/src/main/java/com/brokenbeterraba/vtuberdroidopt/`: interface Android, preferências, câmera, FaceTrack, logs e serviços.
- `app/src/main/cpp/CMakeLists.txt`: biblioteca de ponte C++ e importação da biblioteca Rust.
- `app/src/main/cpp/native_engine_jni.cpp`: funções JNI que encaminham chamadas Java para a API C do motor.
- `app/src/main/jniLibs/arm64-v8a/`: biblioteca nativa Rust produzida durante o workflow.
- `engine/Cargo.toml` e `engine/src/lib.rs`: dependências e implementação do motor Rust.
- `.github/workflows/android-build.yml`: testes e compilação automatizada.

## 2. Fluxo de inicialização e avatar flutuante

A interface principal é uma Activity Android nativa. Ela permite escolher um arquivo de entrada `.model3.json`, selecionar configurações e iniciar/parar o avatar.

Ao iniciar, o app verifica a seleção do modelo e as permissões necessárias. O `OverlayService` cria uma janela via `WindowManager` e uma `SurfaceView` para o motor gráfico. A superfície Android é convertida em `ANativeWindow` na ponte C++.

A ponte `native_engine_jni.cpp` recebe chamadas JNI do serviço e chama funções exportadas pela biblioteca Rust, por exemplo executar/parar o motor, redimensionar a superfície, iniciar motion/expression, enviar FaceTrack e ajustar parâmetros de textura/FPS.

## 3. FaceTrack: origem e caminho dos dados

**Origem:** Google MediaPipe Tasks Vision, Face Landmarker. O Gradle baixa o arquivo oficial `face_landmarker.task` durante `preBuild`, valida tamanho e SHA-256 e falha o build se a validação não corresponder.

**Caminho de execução observado no código:**

1. `OverlayService` abre a câmera usando Android Camera2.
2. A câmera entrega imagens YUV por `ImageReader`.
3. O serviço controla threads separadas para callbacks da câmera e inferência facial. O buffer da câmera é copiado para um bitmap de inferência e a imagem original é liberada; o código limita o trabalho pendente para evitar acumular quadros.
4. O `FaceLandmarker` roda em modo vídeo no próprio dispositivo e retorna landmarks, blendshapes e matriz facial.
5. O serviço calcula valores de cabeça/olhos/boca/expressões, aplica sensibilidades, suavização e calibração de referência.
6. Os valores são enviados por métodos JNI para o motor Rust. O FaceTrack não envia o bitmap ao renderizador: envia valores numéricos.

O Face Landmarker fornece 478 landmarks e 52 categorias de blendshape, além da transformação facial. A opção de quantidade de pontos na tela de diagnóstico limita a quantidade desenhada/encaminhada para prévia; ela não altera a malha calculada internamente pelo MediaPipe.

O código usa uma calibração neutra inicial de blendshapes por sessão. Para obter melhor referência, o usuário deve ativar a câmera olhando para frente e com expressão relaxada.

### Suavização temporal e rotação

A ponte JNI usa uma sequência ímpar/par para publicar um conjunto consistente dos 14 canais. O motor Rust utiliza essa sequência para detectar quando chegou uma nova amostra de inferência. A velocidade das expressões é calculada usando o tempo monotônico entre resultados do FaceLandmarker, não o intervalo do renderizador. O renderizador usa seu próprio delta apenas para interpolar o valor filtrado. Os canais de cabeça, olhar, pálpebras, boca e expressão usam respostas diferentes para manter a cabeça responsiva sem deixar sobrancelhas/sorriso saltarem a cada resultado de baixa frequência.

A câmera fornece frameRotation ao FaceLandmarker como metadado de rotação; a conversão de pose existente aplica a compensação correspondente. Se um quadro retornar uma matriz facial inválida, o serviço mantém a última pose válida e ainda aproveita os blendshapes válidos daquele quadro. Isso evita um retorno instantâneo da cabeça à posição neutra por causa de uma única matriz inválida.

A correção de visibilidade das pálpebras agora é limitada e a opção de vincular olhos em cabeça virada é desativada por padrão. Quando habilitada, ela aproxima os dois olhos da média de suas aberturas, sem forçar ambos a adotar o valor mais aberto. Os testes automatizados verificam essa limitação e a separação entre relógio de inferência e relógio de renderização.

O mapeamento para parâmetros Cubism depende do avatar. O código procura parâmetros conhecidos, como rotação da cabeça, olhos, olhar, boca, sobrancelhas e bochechas; modelos que não tenham IDs compatíveis podem não reagir a todos os controles. Não é correto prometer que qualquer modelo terá todas as expressões.

## 4. Motor Live2D: origem e renderização

**Origem:** o motor usa a biblioteca Rust [Mocari](https://github.com/Eatgrapes/Mocari), fixada em `engine/Cargo.toml` no commit `5037e7182c66f3717deedc81f0202c759110218c`. A dependência está declarada como MIT. Mocari fornece o carregamento/runtime e componentes de animação para modelos compatíveis com Cubism. É uma implementação de terceiros, não o SDK oficial da Live2D.

O motor Rust carrega o modelo a partir do `.model3.json` e dos arquivos referenciados por ele. Entre os componentes usados no código estão `ModelAnimator`, `MotionManager`, `ExpressionManager`, `EyeBlink`, `Breath`, `LipSync` e `Physics3`. A primeira motion do grupo `Idle` é preferida; se não existir, o código procura a primeira motion disponível. Expressões não são ativadas automaticamente apenas por estarem listadas no JSON.

**Renderização:** o motor usa `wgpu 30` e configura explicitamente `wgpu::Backends::GL`. A instância cria uma superfície a partir da janela Android NDK e solicita um adaptador de baixo consumo compatível com essa superfície. O código não seleciona Vulkan nem implementa fallback Vulkan.

O renderizador limpa a superfície com transparência e desenha o modelo. A composição transparente final depende das capacidades de alpha expostas pelo driver/superfície Android; o código registra os modos disponíveis e avisa se só houver alpha opaco.

## 5. Texturas e memória

O motor implementa um `MobileAssets` como `AssetSource`. A leitura de PNG é serializada, valida dimensões, limita o lado máximo da textura e pode redimensionar imagens que ultrapassem o limite configurado. Texturas redimensionadas podem ser armazenadas em cache; o cache tem limite de tamanho e remove entradas antigas quando ultrapassa o teto.

A configuração de textura é encaminhada do Android ao Rust por JNI. A tela avançada oferece limites de lado e orçamento de memória. O orçamento controla a memória de texturas decodificadas, não representa o consumo total de RAM do aplicativo: câmera, MediaPipe, runtime, buffers gráficos e Android também consomem memória.

Portanto, não há base para afirmar que o aplicativo inteiro usa apenas 64 MB ou que cabe garantidamente em 2 GB de RAM. Isso precisa ser medido em aparelhos físicos.

## 6. Câmera, FPS e áudio

- Camera2 escolhe uma saída de câmera entre os tamanhos e faixas anunciados pelo aparelho. O perfil automático prefere o maior fluxo convencional até 640×480; se o aparelho não oferecer um tamanho dentro desse limite, escolhe o menor fluxo disponível. O FaceTrack não processa 720p/1080p/2K/4K, evitando capturar imagens maiores para reduzi-las logo depois.
- Quando os planos YUV são buffers diretos, a conversão YUV_420_888 → RGBA_8888 é feita por JNI diretamente no Bitmap; se o driver não fornecer buffers diretos ou a conversão nativa falhar, a rotina Java anterior permanece como fallback.
- O renderizador pode reduzir automaticamente metas acima de 30 FPS para 30 após sobrecarga sustentada e só tenta recuperar a meta após folga contínua. O limite usa tempo de trabalho CPU até o envio/present da fila, não timestamps de conclusão da GPU; portanto, não substitui medição em hardware.
- Câmera, renderizador e física têm configurações separadas.
- A física do motor usa passo fixo com acumulador e limite de etapas por frame.
- O microfone usa `AudioRecord` em PCM mono 16 kHz e calcula um nível RMS que é encaminhado ao controlador LipSync. Isso é sincronização por volume, não reconhecimento de fonemas.
- O efeito visível de lip sync depende dos parâmetros de boca implementados no modelo.

## 7. Shizuku / ADB e olhar por toque

O código atual contém um `Shizuku.UserService`, uma interface AIDL e uma tela de depuração para iniciar/parar captura de eventos de toque. A intenção é usar a identidade ADB shell e `getevent` para ler coordenadas do dispositivo de entrada e encaminhá-las como direção do olhar.

Apesar de haver implementação no repositório, esta integração deve ser considerada **experimental/incompleta** nesta Alpha. Precisa ser refeita/revisada e validada em diferentes versões Android e fabricantes antes de ser divulgada como suporte confiável. Ela não é requisito para o FaceTrack por câmera.

## 8. Diagnóstico e logs

O projeto inclui logs persistentes de aplicação e captura de buffers logcat, além de métricas periódicas como PSS, heap nativo, heap Java, CPU, threads, FPS de câmera/inferência e quadros descartados. A exportação de logs pode ser usada para investigar problemas em aparelhos reais.

## 9. Estado de compatibilidade

| Item | Estado nesta Alpha |
|---|---|
| Android 9+ | mínimo configurado no Gradle (API 28) |
| Android 5–8.1 | não suportado; objetivo futuro de adaptação |
| arm64-v8a | única ABI empacotada |
| OpenGL ES / wgpu GL | backend selecionado no código; depende do driver |
| Vulkan | não utilizado |
| MediaPipe Face Landmarker | dependência e modelo integrados; precisa de teste por aparelho |
| Mocari / runtime Cubism-compatível | integrado; compatibilidade varia por modelo |
| Shizuku / ADB touch gaze | código existente, mas precisa ser refeito e validado |
| 2 GB RAM / quad-core | meta de otimização, não certificação |
| Android 5 em tablets antigos | intenção futura, não compatibilidade atual |

## 10. Como o CI verifica o projeto

O workflow configura JDK 17, Android SDK/NDK e Rust, executa `cargo test --lib`, compila a biblioteca Rust para `arm64-v8a`, executa testes unitários Android, monta o APK e verifica a presença das duas bibliotecas nativas e o relacionamento SONAME/DT_NEEDED.

Uma execução verde comprova compilação, testes automatizados existentes e empacotamento. Não comprova FPS, consumo de RAM, estabilidade da câmera ou compatibilidade com todos os modelos e GPUs.
