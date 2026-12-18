# Citizen Hub — commande /citizen

NeoForge 21.1.215 · Minecraft 1.21.1 · Java 21 · mod ID `citizenhub`

## Compiler
GitHub compile tout seul à chaque envoi : le .jar est dans **Releases** du dépôt.
Sur PC : `gradlew build`.
JAR : `build/libs/citizenhub-1.5.0.jar` → à mettre côté serveur ET joueurs (via Citizen Updater).

## Ce que fait le mod
- `/citizen` ouvre un parchemin : registres à gauche (Économie, Hibou postal, Recettes, Chasse…), commandes en fiches à droite.
- **Barre de recherche** en haut : il suffit de taper (sans accents si on veut, « eclipse » trouve « Éclipses »).
  Les résultats de tous les registres s'affichent regroupés ; ↑↓ pour choisir, Entrée pour lancer,
  Échap efface la recherche (un 2e Échap ferme). Tab / Maj+Tab : registre suivant / précédent.
- Pastilles : nombre de commandes de chaque registre (ou de résultats pendant une recherche).
- **Joueurs / staff séparés** : un joueur ne reçoit AUCUNE commande staff (filtrage côté serveur). Le staff voit
  ses registres sous « ✦ Staff ✦ » et, dans un registre joueur, ses commandes sous « Réservé au staff ».
  Un admin Citizen Admin hors service retrouve seulement « Prendre son service ».
- Clic sur une commande = elle est lancée avec les droits du joueur (comme s'il l'avait tapée).
  Les commandes marquées ✎ sont pré-remplies dans le chat pour compléter les arguments.
- Pendant la lecture, le joueur tient un parchemin à deux mains, visible par les autres joueurs (et par lui en F5).
  C'est purement visuel : l'inventaire n'est jamais modifié, rien ne peut être perdu.
- Le parchemin est rangé dès que le menu se ferme (Échap, autre menu, déconnexion, mort, changement de dimension).
- Message de bienvenue à chaque connexion avec un bouton cliquable [Ouvrir le parchemin].
- `/site` : lien cliquable vers le site du royaume (citizenrp.fr), aussi dans la section « Site du royaume » du parchemin.
  Les joueurs console voient l'adresse écrite en clair.
- `/citizen reload` (op) : recharge la config sans redémarrer.
- **Tous les mods Citizen** ont leur section (économie, hibou, guildes, factions, mancie, santé, métiers, mondes,
  vote, voix, boutique, affiches, interface, tickets, admin, noms/aura/Tab/starter, tailleur, inventaires, chunks,
  constructions, statues, Discord, Bedrock, logs…). Les commandes ont été relevées dans le code de chaque mod.
- **Découverte automatique** : un mod Citizen installé dont les commandes ne sont pas dans le fichier obtient
  quand même sa section. Un futur mod apparaît donc tout seul dans /citizen. Les sous-commandes au nom « staff »
  (`motsAdmin` : recharger, admin, donner, test, reset…) y sont toujours réservées au staff, même sans permission.
- **Danses** : section Danses, ou `/citizen danse <gigue|ronde|reverence|dragon|victoire|barde|applaudir>`
  (raccourci `/danse …`). Touche **C** : ouvre le parchemin (modifiable dans Options > Commandes). Le personnage danse, visible par tous les joueurs qui ont le mod ; la caméra passe en
  vue de dos pendant la danse. **Pour arrêter : avancer** (ou bouger, sauter, s'accroupir). `/citizen danse stop` marche aussi.
- La colonne des sections défile à la molette quand il y en a beaucoup.
- Joueurs console (Citizen Bedrock) : `/citizen` s'ouvre en menu Xbox natif (sections → commandes).
- Joueurs PC sans le mod : `/citizen` affiche une liste cliquable dans le chat. Le mod n'empêche personne de se connecter.

## Configuration : `config/citizen/citizen_hub.json`
Créé au premier démarrage du serveur.
- `titre`, `niveauAdmin` (2 = op), `messageConnexionActif`, `messageConnexion`
- `siteAdresse` (lien donné par `/site`, par défaut `https://citizenrp.fr`), `siteMessage` (texte au-dessus du lien)
- `sections[]` : `nom`, `icone` (ex. `minecraft:feather`), `mod` (mod ID : la section s'affiche si le mod est installé),
  `description`, `admin`, `entrees[]`
- `entrees[]` : `nom`, `commande` (sans `/`), `mode` (`executer` ou `suggerer`), `admin`, `description`

- Mode `client` : commande d'un mod installé seulement sur le PC du joueur (ex. `/interface`).
- `decouverteAuto` (true/false), `modsCitizen` (mods à inclure en plus de ceux en `citizen…`),
  `commandesMasquees` (commandes à ne pas ajouter automatiquement), `motsAdmin` (sous-commandes découvertes
  toujours réservées au staff).
- **Mise à jour** : quand Citizen Hub ajoute des nouveautés, elles sont ajoutées à ton fichier existant
  (copie de l'ancien dans `citizen_hub.json.bak`). Tes propres sections et modifications sont gardées.
  Une commande « executer » qui demande des arguments est automatiquement proposée « à compléter » (✎).

**Détection automatique** : une entrée n'apparaît que si sa commande existe réellement sur le serveur ET que le
joueur a le droit de l'utiliser. Les entrées des mods pas installés ou des commandes mal nommées sont donc
simplement masquées — corrige le nom dans le JSON puis `/citizen reload`.

## Réglages visuels
Position du parchemin en main : bloc `display` de
`assets/citizenhub/models/item/parchemin_citizen.json` (rechargeable en jeu avec F3+T).
