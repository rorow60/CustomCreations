# CustomCreations (Paper 26.3 + Geyser)

Ajoute 7 créations Blockbench : 2 épées, sapin de Noël, cadeaux, buisson de baies, pommier, pingouin de compagnie.

## Compiler via GitHub
1. Crée un dépôt GitHub et pousse tout le contenu de ce dossier (`git init`, `git add .`, `git commit`, `git push`).
2. L'onglet **Actions** compile automatiquement (JDK 25 + Gradle) : télécharge l'artefact `CustomCreations` (jar + packs).
3. Pour une release : `git tag v1.0.0 && git push --tags` publie le jar et les packs.
   En local : `gradle build` (JDK 25) -> `build/libs/CustomCreations-1.0.0.jar`.

## Installation
1. Mets le jar dans `plugins/`.
2. Lancer le serveur une fois : le plugin extrait les packs dans `plugins/CustomCreations/pack/`
   et, si Geyser est présent, copie le pack Bedrock et les mappings dans `plugins/Geyser-Spigot/`.
3. **Java** : fournir `customcreations-java.zip` aux joueurs. Dans `config.yml` :
   `resource-pack.mode: self-host` (+ `public-host`, port TCP ouvert) ou `external` (+ `url`).
4. **Bedrock** : `enable-custom-content: true` dans la config Geyser, puis **redémarrer** (Geyser ne lit les packs qu'au démarrage).
5. `/cc give <joueur> <id>` ; `/cc list` pour les ids.

## Fonctionnement
- Items = `item_model` (1.21.4+) sur `paper` / `netherite_sword`, ids `customcreations:<id>`.
- Décors et pingouin = armor stand invisible portant le modèle en casque (Bedrock n'a pas d'item_display,
  Geyser sait afficher un armor stand + casque custom). Clic droit = pivoter, clic gauche = récupérer.
- Pingouin = armor stand qui suit son propriétaire (aucune animation Blockbench).

## Régénérer les packs
Modifier `models/*.bbmodel` puis `python3 tools/convert.py` (Pillow + numpy). Constantes réglables en haut :
`HEAD_SCALE`, `STAND_OFFSET`.

## Limites connues (non testé en jeu)
- Le plugin n'a pas pu être compilé ni lancé dans mon environnement (pas d'accès au réseau / à Paper).
- Animations Blockbench (balancement arbres/buisson, marche du pingouin) non reprises : il faut un moteur
  de modèles (BetterModel, ModelEngine) côté Java, et rien d'équivalent n'existe pour Bedrock via Geyser.
- Textures animées de la Dreaded Blade : animées en Java, première image seulement sur Bedrock.
- Armes sur Bedrock : icône 2D en main (modèle 3D tenu à régler à la main via un attachable).
- Position/échelle Bedrock des décors (`BEDROCK_Y_OFFSET`) à ajuster en jeu si le modèle flotte ou s'enfonce.
- Pas d'intégration WorldGuard/claims pour la pose.
