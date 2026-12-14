# Compatibilidade de modelos Live2D e ajuste do FaceTrack

Este documento descreve os recursos que tornam o VtuberDroid Opt utilizável com
modelos Cubism 3/4/5 compatíveis com o runtime Mocari (`.model3.json` + `.moc3`), mesmo quando o modelo
não traz arquivos de expressão (`.exp3.json`) ou usa nomes de parâmetro fora do
padrão.

> Cubism 2 (`.moc`, `model.json`) **não** é suportado: o runtime Mocari lê
> somente Cubism 3/4/5.

## 1. Controles do modelo (roupas, acessórios, camadas)

`Configurações avançadas → Controles do modelo`

Ao carregar um modelo, o motor grava `files/engine-state/model-info.json` com
as partes e os parâmetros do modelo. A tela lê o `DisplayInfo` (`.cdi3.json`)
para mostrar nomes legíveis e agrupar parâmetros; quando esse arquivo ou algum
nome não existe, usa o ID técnico como fallback. A busca considera nome, ID e
grupo. Marcar um item **força** o valor; desmarcar devolve o controle ao modelo.

* **Partes**: opacidade de 0% (oculta) a 100% (visível). É assim que se liga e
  desliga roupa, chapéu, óculos ou qualquer camada que exista como parte
  independente no modelo, mesmo sem `.exp3.json`. Uma roupa desenhada dentro
  da mesma malha de outra parte não pode ser removida separadamente.
* **Parâmetros**: valor fixo entre o mínimo e o máximo do parâmetro (por
  exemplo, troca de pose ou de acessório controlada por parâmetro).

As mudanças valem em tempo real e são salvas por modelo em
`files/engine-state/overrides-<chave>.txt`. Elas são reaplicadas toda vez que o
mesmo modelo for carregado. "Remover todos os ajustes deste modelo" limpa tudo.

## 2. Ajuste fino do rastreamento

`Configurações avançadas → Ajuste fino do rastreamento`

Para cada um dos 14 canais do rosto (cabeça yaw/pitch/roll, olhar X/Y, abertura
dos olhos, boca, sobrancelhas, sorriso dos olhos e bochechas):

* **Ganho positivo** e **ganho negativo** separados (0–400%). Permite, por
  exemplo, olhar para cima com mais intensidade do que para baixo.
* **Zona morta** (0–50%): ignora movimentos pequenos e tremor.
* **Inverter direção**.

Esses ajustes se somam às sensibilidades já existentes em Configurações
avançadas e são aplicados no motor em tempo real, sem reiniciar o avatar. Com
tudo em 100% / 0% / desligado, o comportamento é idêntico ao anterior.

## 3. Mapa de parâmetros por modelo (`vtuberdroid-map.txt`)

Para modelos com parâmetros personalizados, crie o arquivo
`vtuberdroid-map.txt` **na mesma pasta do `.model3.json`**:

```text
# canal = IdDoParametro, gain=<ganho>, offset=<deslocamento>
mouth_open = ParamMouthOpenY, gain=1.2
head_yaw   = ParamAngleX
gaze_x     = ParamEyeBallX, gain=0.8
brow_left  = ParamBrowLY, offset=0.1
cheek      = ParamCheek
```

* Canais válidos: `head_yaw`, `head_pitch`, `head_roll`, `gaze_x`, `gaze_y`,
  `eye_left_open`, `eye_right_open`, `mouth_open`, `mouth_form`, `brow_left`,
  `brow_right`, `eye_smile_left`, `eye_smile_right`, `cheek`.
* A **primeira** linha de um canal substitui o parâmetro padrão; linhas extras
  do mesmo canal acrescentam saídas adicionais (útil quando um movimento aciona
  vários parâmetros).
* `#` inicia comentário. Linhas inválidas são ignoradas.

## 4. Cache de texturas v2 e uso de memória

* A chave do cache passa a ser caminho + tamanho + data de modificação +
  resolução alvo. O PNG original deixou de ser lido e processado por inteiro a
  cada carregamento; num acerto de cache só os 24 primeiros bytes são lidos.
* Os arquivos do cache usados mais recentemente são preservados; os mais
  antigos são removidos quando o limite é excedido.
* Se o orçamento de memória de texturas for excedido ao carregar um modelo, o
  motor reduz a resolução máxima pela metade (mínimo de 256 px) e tenta de
  novo, em vez de falhar.
* O cache antigo (`vtuberdroid-textures-v1`) é apagado automaticamente.

## 5. Formato dos arquivos de estado

`overrides-<chave>.txt`: uma entrada por linha, separada por tabulação:
`P<TAB>IdDaParte<TAB>opacidade` ou `R<TAB>IdDoParametro<TAB>valor`.
