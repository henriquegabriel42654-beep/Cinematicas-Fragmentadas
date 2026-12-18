# Cinemáticas Fragmentadas 0.1.1

- Tirado do jar o mod de exemplo que veio do modelo do repositório (podia dar erro ao abrir o jogo). Nada mudou nas cenas.

# Cinemáticas Fragmentadas 0.1.0

Primeira versão.

- Cena de abertura do **Ferrous Wroughtnaut** (Mowzie's Mobs): ao entrar na Câmara de Ferro e enxergar o boss, a câmera sai da sua visão, passeia em volta dele e fecha no rosto. Aparece "Fragmento de Ferro — Ferrous Wroughtnaut — O Guardião da Câmara de Ferro", com som e tremor de tela.
- Faixas pretas de cinema, sem HUD, fade para preto no fim.
- Toca uma vez por boss (fica gravado no boss). Em multiplayer, quem estiver perto vê junto.
- Durante a cena: jogadores e boss não levam dano, o boss fica parado e os monstros não miram em quem está na cena. No fim, o boss já mira no jogador mais próximo.
- Tecla para pular (padrão Enter, muda em Controles).
- A câmera não atravessa paredes: se um quadro cair dentro de um bloco, ela para antes.
- Cenas configuráveis em `config/cinematicasfragmentadas/cenas.json`.
- Comandos (operador): `/cinematica tocar <boss>`, `/cinematica resetar [raio]`, `/cinematica recarregar`, `/cinematica parar`.
