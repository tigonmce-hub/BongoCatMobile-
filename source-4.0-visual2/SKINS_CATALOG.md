# Catálogo de skins 2D do Bombi

O Bombi mantém a skin Classic como padrão. As skins adicionais são independentes e podem ser selecionadas no painel flutuante.

## Skins disponíveis

- **Classic** — arte padrão do Bombi, preservada sem os sprites do pacote Mver.
- **Mver** — personagem independente baseado no modo `morekeys` do pacote Bongo Cat Mver; usa mouse, braço, teclado e estados de pata próprios.
- **RGB Pack** — variação visual com boné colorido e RGB.
- **Green Screen Pack #4** — variação visual de cenário.
- **BongoCat React** — base 2D com poses independentes para as patas esquerda e direita.
  - Arte: kaustubhxd
  - Repositório: https://github.com/kaustubhxd/bongocat-react
  - Licença: MIT; aviso em `THIRD_PARTY_SKINS/BONGOCAT-REACT-MIT.txt`

Os arquivos de arte de terceiros são mantidos separados dos recursos originais do Bombi e incluem seus avisos de licença.

- **BongoCat React** usa o teclado PNG recortado da cena Classic e alterna as imagens UP/DOWN de cada pata conforme o evento de tecla.
- **Mver** usa somente os assets do modo `morekeys`; os sprites `keybordonly` não são misturados com a cena de mouse.

## Observação de compatibilidade

Modelos Live2D e pacotes que fornecem apenas uma cena completa com teclado embutido não são importados como skins 2D do Bombi, porque não preservam o mesmo comportamento de teclado, mouse e personalização de periféricos.
