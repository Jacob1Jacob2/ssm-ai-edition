Ability Art: where the pictures of the ability tools come from
===============================================================

Every ability's tool has a picture that looks like the ability (Ability Art, switched in /settings).
Each one is the game's own tool with its colours changed: no pixel is added or taken away.

  art.txt                  what colour each pixel of each tool becomes, one entry per ability
  tools/ArtTool.java       reads art.txt and writes the pictures (run with: java tools/ArtTool.java ...)
  user-chicken_missile.png the Chicken Missile as the owner drew it; it goes into the pack exactly as drawn
  user-egg_blaster.png     the Egg Blaster as the owner first drew it; drawn again in art.txt on
                           2026-12-06 at their word, so this one is kept but no longer used

Besides the picture itself ArtTool makes, for every tool:
  <id>_gold / _ruby / _copper / _crystal   the same picture with the handle in that material
  <id>_diamond                             the whole picture tinted diamond blue (a tool with the Ability Upgrade)

The plugin carries the result as src/main/resources/pack/ability-art.zip:

  java tools/ArtTool.java check art.txt
  java tools/ArtTool.java pack art.txt ../../src/main/resources/pack/ability-art.zip

Not in this folder: the game's own tool pictures that art.txt starts from (classic/iron_axe.png,
iron_sword.png, iron_shovel.png, iron_pickaxe.png, iron_hoe.png and the five diamond_ ones: the
"Programmer Art" tools; and vanilla/textures__item__bow.png with its three bow_pulling pictures).
They are Mojang's, so they are not republished here. Take them out of your own copy of the game
into "classic" and "vanilla" folders beside art.txt before running ArtTool.
