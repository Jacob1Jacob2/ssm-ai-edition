Ability Art: where the pictures of the ability tools come from
===============================================================

Every ability's tool has a picture that looks like the ability (Ability Art, switched in /settings).
Each one is the game's own tool with its colours changed: no pixel is added or taken away.

  art.txt                  what colour each pixel of each tool becomes, one entry per ability
  tools/ArtTool.java       reads art.txt and writes the pictures (run with: java tools/ArtTool.java ...)
  user-chicken_missile.png the two pictures the owner drew themself; they go into the pack
  user-egg_blaster.png     exactly as drawn

The plugin carries the result as src/main/resources/pack/ability-art.zip:

  java tools/ArtTool.java check art.txt
  java tools/ArtTool.java pack art.txt ../../src/main/resources/pack/ability-art.zip

Not in this folder: the game's own tool pictures that art.txt starts from (classic/iron_axe.png,
iron_sword.png, iron_shovel.png, iron_pickaxe.png, iron_hoe.png: the "Programmer Art" tools; and
vanilla/textures__item__bow.png with its three bow_pulling pictures). They are Mojang's, so they
are not republished here. Take them out of your own copy of the game into "classic" and "vanilla"
folders beside art.txt before running ArtTool.