package fr.citizen.hub.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import fr.citizen.hub.CitizenHub;
import net.neoforged.fml.loading.FMLPaths;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fichier config/citizen/citizen_hub.json (côté serveur).
 * Rechargeable à chaud avec /citizen reload.
 *
 * Mise à jour automatique : quand une nouvelle version de Citizen Hub ajoute des sections ou des
 * commandes par défaut, elles sont ajoutées au fichier existant (une copie .bak est gardée).
 * Les sections et entrées que l'admin a écrites ou modifiées ne sont jamais écrasées.
 */
public final class HubConfig {
    private HubConfig() {}

    /** À augmenter à chaque fois que les valeurs par défaut changent. */
    public static final int VERSION_DEFAUTS = 7;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static Data data = defaults();

    /** Anciennes commandes par défaut qui n'existaient pas (mauvais noms) : retirées lors de la mise à jour. */
    private static final Set<String> COMMANDES_RETIREES = Set.of(
            "eclipse next", "eclipse start", "citizeninventaire", "citizeninventaire ");

    static final List<String> MOTS_ADMIN = List.of(
            "recharger", "reload", "test", "tester", "give", "donner", "reset", "definir", "set", "setspawn",
            "supprimer", "delete", "remove", "forcer", "force", "console", "config", "ajouter", "add", "vider",
            "clear", "lancer", "start", "stop", "arreter", "planifier", "sync", "flush", "op", "ban", "kick",
            "warn", "tp", "creer", "importer", "charger", "decharger", "guerir", "blesser", "relever", "spawn",
            "summon", "enseigner", "valider", "accorder", "tresorerie", "treasury");

    public static Data get() {
        return data;
    }

    public static Path path() {
        return FMLPaths.CONFIGDIR.get().resolve("citizen").resolve("citizen_hub.json");
    }

    /** @return null si OK, sinon le message d'erreur. */
    public static String load() {
        Path p = path();
        try {
            if (!Files.exists(p)) {
                Files.createDirectories(p.getParent());
                write(p, defaults());
                CitizenHub.LOGGER.info("[CitizenHub] Fichier créé : {}", p);
            }
            Data d;
            try (Reader r = Files.newBufferedReader(p, StandardCharsets.UTF_8)) {
                d = GSON.fromJson(r, Data.class);
            }
            if (d == null) throw new IllegalStateException("fichier vide");
            d.sanitize();
            if (d.versionDefauts < VERSION_DEFAUTS) {
                int added = migrate(d);
                d.versionDefauts = VERSION_DEFAUTS;
                Files.copy(p, p.resolveSibling("citizen_hub.json.bak"), StandardCopyOption.REPLACE_EXISTING);
                write(p, d);
                CitizenHub.LOGGER.info("[CitizenHub] Parchemin mis à jour : {} ajout(s) (ancienne version gardée dans citizen_hub.json.bak)", added);
            }
            data = d;
            CitizenHub.LOGGER.info("[CitizenHub] {} section(s) chargée(s)", data.sections.size());
            return null;
        } catch (Exception ex) {
            CitizenHub.LOGGER.error("[CitizenHub] Erreur de lecture de {} : {}", p, ex.toString());
            return ex.getMessage() == null ? ex.toString() : ex.getMessage();
        }
    }

    private static void write(Path p, Data d) throws Exception {
        try (Writer w = Files.newBufferedWriter(p, StandardCharsets.UTF_8)) {
            GSON.toJson(d, w);
        }
    }

    /** Ajoute au fichier de l'admin les sections / commandes par défaut qui lui manquent. */
    private static int migrate(Data d) {
        int added = 0;
        Data def = defaults();
        for (Section s : d.sections) {
            s.entrees.removeIf(e -> COMMANDES_RETIREES.contains(e.commande));
        }
        for (Section ds : def.sections) {
            Section mine = null;
            for (Section s : d.sections) {
                if (norm(s.nom).equals(norm(ds.nom))) { mine = s; break; }
            }
            if (mine == null) {
                // Nouvelle section : insérée avant la section d'administration du parchemin (toujours en dernier).
                int at = d.sections.size();
                for (int i = 0; i < d.sections.size(); i++) {
                    if (d.sections.get(i).entrees.stream().anyMatch(e -> e.commande.equals("citizen reload"))) { at = i; break; }
                }
                d.sections.add(at, ds);
                added++;
                continue;
            }
            if (mine.mod.isBlank()) mine.mod = ds.mod;
            if (mine.mod.equals("citizencompetences")) {
                // La touche des compétences est passée de K à O.
                mine.description = mine.description.replace("touche K.", "touche O (missions, points et améliorations).");
                for (Entree e : mine.entrees) e.description = e.description.replace("touche K", "touche O");
            }
            if (mine.description.isBlank()) mine.description = ds.description;
            for (Entree de : ds.entrees) {
                boolean exists = mine.entrees.stream().anyMatch(e -> norm(e.commande).equals(norm(de.commande)));
                if (!exists) { mine.entrees.add(de); added++; }
            }
        }
        return added;
    }

    private static String norm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ modèle JSON

    public static class Data {
        /** Ne pas modifier à la main : sert à ajouter les nouveautés des mises à jour de Citizen Hub. */
        public int versionDefauts = 0;
        public String titre = "Registre du Royaume de Citizen";
        /** Niveau de permission vanilla requis pour les entrées marquées "admin" (2 = opérateur). */
        public int niveauAdmin = 2;
        /** Message envoyé à chaque connexion (cliquable : ouvre /citizen). */
        public boolean messageConnexionActif = true;
        public String messageConnexion = "Bienvenue dans le royaume de Citizen ! Banque, entreprises, courrier, recettes, danses… tout se gère depuis ton parchemin : tape /citizen. Rappel : portes et clés sont l'affaire du menuisier.";
        /**
         * Ajoute automatiquement une section pour chaque mod Citizen installé dont les commandes
         * ne sont pas déjà dans ce fichier (nouveaux mods compris). Ainsi aucun mod n'est oublié.
         */
        public boolean decouverteAuto = true;
        /** Mods pris en compte par la découverte automatique en plus de ceux dont l'ID commence par "citizen". */
        public List<String> modsCitizen = new ArrayList<>(List.of("hiboupostal"));
        /** Commandes (premier mot) à ne jamais ajouter automatiquement : doublons, alias… */
        public List<String> commandesMasquees = new ArrayList<>(List.of("voice", "mv", "citizenchunk", "citizenadmin", "recettes", "sort", "citizen", "danse"));
        /**
         * Sous-commandes découvertes automatiquement qui sont toujours réservées au staff, même si le mod
         * n'a pas mis de permission dessus (les mots contenant "admin", "staff" ou "debug" le sont aussi).
         */
        public List<String> motsAdmin = new ArrayList<>(MOTS_ADMIN);
        /** Adresse donnée par /site (lien cliquable dans le chat). */
        public String siteAdresse = "https://citizenrp.fr";
        /** Texte affiché par /site au-dessus du lien. */
        public String siteMessage = "Lore, tutos des mods, recettes, whitelist et launcher : tout est sur le site du royaume.";
        public List<Section> sections = new ArrayList<>();

        void sanitize() {
            if (siteAdresse == null || siteAdresse.isBlank()) siteAdresse = "https://citizenrp.fr";
            siteAdresse = siteAdresse.trim();
            if (!siteAdresse.startsWith("http://") && !siteAdresse.startsWith("https://")) siteAdresse = "https://" + siteAdresse;
            if (siteMessage == null) siteMessage = "";
            if (motsAdmin == null) motsAdmin = new ArrayList<>(MOTS_ADMIN);
            if (titre == null) titre = "Citizen";
            if (messageConnexion == null) messageConnexion = "";
            if (modsCitizen == null) modsCitizen = new ArrayList<>();
            if (commandesMasquees == null) commandesMasquees = new ArrayList<>();
            if (sections == null) sections = new ArrayList<>();
            sections.removeIf(s -> s == null);
            for (Section s : sections) s.sanitize();
        }
    }

    public static class Section {
        public String nom = "";
        /** Objet affiché comme icône, ex. "minecraft:feather". */
        public String icone = "minecraft:paper";
        /** Mod ID : la section s'affiche si ce mod est installé (même sans commande). Laisser vide sinon. */
        public String mod = "";
        public String description = "";
        /** Section entière réservée au staff. */
        public boolean admin = false;
        public List<Entree> entrees = new ArrayList<>();

        void sanitize() {
            if (nom == null) nom = "";
            if (icone == null) icone = "minecraft:paper";
            if (mod == null) mod = "";
            if (description == null) description = "";
            if (entrees == null) entrees = new ArrayList<>();
            entrees.removeIf(e -> e == null);
            for (Entree e : entrees) e.sanitize();
        }

        Section(String nom, String icone, String mod, boolean admin, String description, Entree... entrees) {
            this.nom = nom; this.icone = icone; this.mod = mod; this.admin = admin; this.description = description;
            this.entrees = new ArrayList<>(List.of(entrees));
        }

        @SuppressWarnings("unused") Section() {}
    }

    public static class Entree {
        public String nom = "";
        public String description = "";
        /** Commande SANS le "/" (ex. "ceconomy bank"). */
        public String commande = "";
        /**
         * "executer" = lancée au clic ; "suggerer" = pré-remplie dans le chat pour compléter les arguments ;
         * "client" = commande du mod côté joueur (ex. /interface), lancée sur le PC du joueur.
         * Une entrée "executer" qui demande des arguments est automatiquement proposée en "suggerer".
         */
        public String mode = "executer";
        public boolean admin = false;

        void sanitize() {
            if (nom == null) nom = "";
            if (description == null) description = "";
            if (commande == null) commande = "";
            commande = commande.trim();
            if (commande.startsWith("/")) commande = commande.substring(1);
            if (mode == null) mode = "executer";
        }

        public boolean suggerer() {
            return mode.equalsIgnoreCase("suggerer") || mode.equalsIgnoreCase("suggérer");
        }

        public boolean client() {
            return mode.equalsIgnoreCase("client");
        }

        Entree(String nom, String commande, String mode, boolean admin, String description) {
            this.nom = nom; this.commande = commande; this.mode = mode; this.admin = admin; this.description = description;
        }

        @SuppressWarnings("unused") Entree() {}
    }

    static Entree exe(String nom, String cmd, String desc) { return new Entree(nom, cmd, "executer", false, desc); }
    static Entree exeAdmin(String nom, String cmd, String desc) { return new Entree(nom, cmd, "executer", true, desc); }
    static Entree sug(String nom, String cmd, String desc) { return new Entree(nom, cmd, "suggerer", false, desc); }
    static Entree sugAdmin(String nom, String cmd, String desc) { return new Entree(nom, cmd, "suggerer", true, desc); }
    static Entree cli(String nom, String cmd, String desc) { return new Entree(nom, cmd, "client", false, desc); }

    /**
     * Contenu par défaut, relevé dans le code de chaque mod Citizen. Une entrée dont la commande n'existe
     * pas sur le serveur (ou que le joueur n'a pas le droit d'utiliser) est masquée automatiquement :
     * on peut donc laisser des entrées pour des mods pas encore installés.
     */
    static Data defaults() {
        Data d = new Data();
        d.versionDefauts = VERSION_DEFAUTS;
        List<Section> l = d.sections;

        // ------------------------------------------------------------ joueurs
        l.add(new Section("Économie", "minecraft:gold_ingot", "citizeneconomy", false,
                "Banque du royaume, entreprises, annonces et factures. La monnaie est le PO (bronze 1, argent 10, or 100, platine 1000).",
                exe("Menu de l'économie", "ceconomy", "Ouvre le registre de l'économie."),
                exe("Ma banque", "ceconomy bank", "Ton compte personnel : dépôts, retraits, virements."),
                exe("Mon entreprise", "ceconomy company", "Gérer ton entreprise, tes employés et ton compte pro."),
                exe("Fonder une entreprise", "ceconomy create", "Déposer une demande de création d'entreprise (validée par le staff)."),
                exe("Annonces", "ceconomy announcements", "Lire et publier les annonces du royaume."),
                exe("Panel web de l'entreprise", "ceconomy web", "Reçois dans le chat le lien et un code (5 min) vers le site de gestion de tes entreprises."),
                exe("Recensement", "recensement", "Réservé aux employés de la couronne : recenser un citoyen."),
                exe("Aide", "ceconomy help", "Liste de toutes les commandes de l'économie."),
                exeAdmin("Trésorerie royale", "ceconomy treasury", "Consulter la trésorerie et les taxes perçues."),
                exeAdmin("Administration économie", "ceconomy admin", "Menu d'administration complet de l'économie."),
                exeAdmin("Envoyer les métiers à Discord", "ceconomy discord", "Publie la liste des entreprises / métiers sur Discord."),
                sugAdmin("Donner un coffre d'entreprise", "ceconomy chest give ", "Ajoute le joueur puis le nom de l'entreprise.")));
        l.add(new Section("Hibou postal", "minecraft:feather", "hiboupostal", false,
                "Envoie lettres et colis grâce à ton numéro de hibou. Le courrier arrive dans ta boîte aux lettres si tu es absent.",
                exe("Ouvrir le courrier", "hibou", "Écrire une lettre, envoyer un colis, retrouver ton numéro de hibou."),
                exe("Mon numéro de hibou", "hibou numero", "Le numéro à donner pour recevoir du courrier (et des factures)."),
                exe("Écrire une lettre", "hibou ecrire", "Rédiger une lettre."),
                exe("Envoyer un colis", "hibou colis", "Préparer un colis en carton."),
                sug("Envoyer", "hibou envoyer ", "Ajoute le numéro de hibou du destinataire."),
                sug("Beuglante", "hibou beugler ", "Une lettre qui hurle son message !"),
                exe("Mes contacts", "hibou contacts", "Ton carnet d'adresses."),
                sug("Chercher un numéro", "hibou chercher ", "Retrouver le numéro de hibou d'un joueur."),
                exe("Sceau", "hibou sceau", "Ton sceau personnel pour cacheter tes lettres."),
                exe("Aide", "hibou aide", "Toutes les commandes du hibou postal."),
                exeAdmin("Console des hiboux", "hibou console", "Outils d'administration du courrier.")));
        l.add(new Section("Livre des recettes", "minecraft:crafting_table", "citizencraft", false,
                "Toutes les recettes du royaume. Rappel RP : artefacts, armures, filets, boîtes aux lettres, lettres, cartons et affiches se font chez le forgeron ; portes et clés uniquement chez le menuisier ; nourriture et bière à la taverne ou au restaurant ; la pêche est réservée aux pêcheurs.",
                exe("Ouvrir le livre des recettes", "craft", "Recherche, catégories et onglet Animaux.")));
        l.add(new Section("Plats de la taverne", "minecraft:cooked_beef", "citizennourriture", false,
                "Burger dragonnier, filet de saumon, sauté de poulet… Les plats se préparent à l'établi, réservés à l'entreprise taverne.",
                exe("Recettes de la taverne", "nourriture recettes", "Ingrédients de chaque plat."),
                exeAdmin("Tester les plats", "nourriture test", "Reçois les plats pour les essayer."),
                exeAdmin("Recharger", "nourriture recharger", "Relit la configuration des plats.")));
        l.add(new Section("Guildes", "minecraft:white_banner", "citizenguilds", false,
                "Fonde ou rejoins une guilde, partage un coffre commun et affronte les donjons de guilde. Menu rapide : touche N.",
                exe("Ma guilde", "guild info", "Informations sur ta guilde."),
                exe("Liste des guildes", "guild list", "Toutes les guildes du royaume."),
                sug("Fonder une guilde", "guild create ", "Ajoute le nom de ta guilde."),
                sug("Inviter un joueur", "guild invite ", "Ajoute le nom du joueur."),
                exe("Accepter une invitation", "guild accept", "Rejoindre la guilde qui t'a invité."),
                exe("Refuser une invitation", "guild refuse", "Décliner l'invitation."),
                sug("Déposer", "guild deposit ", "Déposer dans le coffre de la guilde."),
                sug("Retirer", "guild withdraw ", "Retirer du coffre de la guilde."),
                exe("Statistiques", "guild stats", "Activité de ta guilde."),
                exe("Classement des guildes", "guild top", "Les guildes les plus actives."),
                exe("Classement des donjons", "guild dungeons", "Victoires en donjons de guilde."),
                sug("Quitter ma guilde", "guild leave", "Valide avec Entrée pour confirmer."),
                sugAdmin("Administration des guildes", "guild admin ", "list, disband, dungeon, portal, rift…")));
        l.add(new Section("Factions", "minecraft:dragon_head", "citizenfactions", false,
                "Dragonniers et Chasseurs de dragon : grades, emblèmes et lien avec ton dragon.",
                exe("Factions", "factions", "Ouvre le registre des factions."),
                exe("Liste des factions", "factions liste", "Toutes les factions du royaume."),
                exe("Membres", "factions membres", "Les membres de ta faction."),
                exe("Dragons", "factions dragons", "Les dragons liés à ta faction."),
                exeAdmin("Administration des factions", "faction admin", "Créer, modifier, grades, emblèmes, membres…")));
        l.add(new Section("Mancie", "minecraft:blaze_powder", "citizenmancie", false,
                "Pyromancie, Luminomancie, Hématomancie… Maintiens G pour ouvrir la roulette de sorts. Les sorts sont enseignés par le staff.",
                exe("Mes sorts", "sorts", "Les sorts que tu connais."),
                sugAdmin("Enseigner un sort", "mancie donner ", "Ajoute le joueur et le sort."),
                sugAdmin("Enseigner une école", "mancie ecole ", "Ajoute le joueur et l'école de mancie."),
                sugAdmin("Retirer un sort", "mancie retirer ", "Ajoute le joueur et le sort."),
                sugAdmin("Retirer tous les sorts", "mancie vider ", "Ajoute le joueur."),
                sugAdmin("Voir les sorts d'un joueur", "mancie voir ", "Ajoute le joueur."),
                exeAdmin("Liste des sorts", "mancie liste", "Tous les sorts existants.")));
        l.add(new Section("Compétences", "minecraft:experience_bottle", "citizencompetences", false,
                "Gagne des points en récoltant, minant, chassant, pêchant ou en accomplissant des missions, puis améliore ta Vie, ta Force, ton Mana, ton Endurance ou ta Vitesse… ou tente ta Chance. Raccourci : touche O (missions, points et améliorations).",
                exe("Mes compétences", "competences", "Points, améliorations, missions et progression (touche O)."),
                exe("Mes missions", "competences missions", "Liste des missions du royaume."),
                exe("Tenter ma chance", "competences chance", "Améliore au hasard une compétence (coût fixé par le staff)."),
                sug("Améliorer une compétence", "competences ameliorer ", "vie, force, mana, endurance ou vitesse."),
                exeAdmin("Site des compétences", "competences admin site", "Lien du site d'administration (port 30024)."),
                sugAdmin("Donner des points", "competences admin donner ", "Ajoute le joueur puis le nombre de points."),
                sugAdmin("Retirer des points", "competences admin retirer ", "Ajoute le joueur puis le nombre de points."),
                sugAdmin("Valider une mission", "competences admin mission ", "Ajoute le joueur puis l'identifiant de la mission."),
                sugAdmin("Voir un joueur", "competences admin voir ", "Ajoute le joueur."),
                sugAdmin("Remettre à zéro", "competences admin reset ", "Ajoute le joueur (points rendus)."),
                exeAdmin("Recharger", "competences admin recharger", "Relit competences.json.")));
        l.add(new Section("Santé", "minecraft:red_dye", "citizenmedical", false,
                "Blessures, saignements, bandages et boiterie. Les médecins de l'hôpital examinent avec Alt + clic droit.",
                exe("Mon état de santé", "medical", "Tes blessures en cours."),
                exe("Aide médicale", "medical aide", "Comment se soigner et trouver un médecin."),
                sug("Examiner un patient", "medical examiner ", "Médecins : ajoute le nom du patient."),
                sug("Soigner un patient", "medical soigner ", "Médecins : ajoute le nom du patient."),
                exe("Poser le blessé", "medical poser", "Déposer la personne que tu portes."),
                sugAdmin("Guérir un joueur", "medical guerir ", "Ajoute le joueur."),
                sugAdmin("Relever un joueur", "medical relever ", "Ajoute le joueur."),
                sugAdmin("Blesser un joueur", "medical blesser ", "Ajoute le joueur et la blessure."),
                exeAdmin("Hôpital", "medical hopital", "Réglages de l'hôpital."),
                exeAdmin("Recharger", "medical recharger", "Relit la configuration médicale.")));
        l.add(new Section("Métiers", "minecraft:smithing_table", "citizenmetiers", false,
                "Certains crafts sont réservés aux entreprises (forgeron, menuisier, taverne, potionniste…).",
                exe("Règles des métiers", "metiers regles", "Quels crafts sont réservés à quel métier."),
                sugAdmin("Métier d'un joueur", "metiers joueur ", "Ajoute le joueur."),
                sugAdmin("Définir un métier", "metiers definir ", "Associer un emblème à un métier."),
                exeAdmin("Statut", "metiers statut", "Liaison avec Citizen Economy."),
                exeAdmin("Test", "metiers test", "Vérifie tes propres restrictions."),
                exeAdmin("Recharger", "metiers recharger", "Relit la configuration des métiers.")));
        l.add(new Section("Réalisme", "minecraft:leather_chestplate", "citizenrealisme", false,
                "Poids et encombrement (plus tu portes, plus tu ralentis), cases limitées et sacs, crafts avec durée, outils d'artisan et taux de réussite, enchantement par rituel avec catalyseurs.",
                exe("Mon équipement", "realisme", "Poids porté, sac équipé et nombre de cases utilisables."),
                exe("Comment fabriquer ?", "realisme craft", "Durée des crafts, taux de réussite et outils d'artisan (marteau, scie, aiguille)."),
                exe("Rituel d'enchantement", "realisme rituel", "Catalyseurs demandés, taux de réussite et risques d'échec."),
                exe("Retirer mon sac", "realisme sac retirer", "Retire le sac équipé (il doit être vide)."),
                exeAdmin("Recharger les réglages", "realisme admin recharger", "Relit realisme.json sans redémarrer."),
                sugAdmin("Donner un objet", "realisme admin donner ", "Objets : marteau, scie, aiguille, sacoche ou sacados, puis le joueur (facultatif).")));
        l.add(new Section("Quêtes", "minecraft:writable_book", "citizenquetes", false,
                "Des messagers du château parcourent le royaume et proposent des quêtes. Ta quête en cours s'affiche à droite de l'écran ; la récompense est virée sur ton compte en banque.",
                exe("Ma quête", "quete", "Voir la quête en cours et son avancement."),
                sug("Abandonner ma quête", "quete abandonner", "Valide avec Entrée dans le chat pour confirmer l'abandon."),
                exeAdmin("Aide quêtes (staff)", "quetes", "Toutes les commandes d'administration des quêtes."),
                exeAdmin("Prochain messager", "quetes prochain", "Heure du prochain messager et messagers en route."),
                sugAdmin("Envoyer un messager", "quetes envoyer ", "Vers toi, ou ajoute le nom d'un joueur."),
                sugAdmin("Annuler la quête d'un joueur", "quetes annuler ", "Ajoute le nom du joueur."),
                sugAdmin("Définir le château", "quetes chateau", "Le château devient ta position actuelle (valide avec Entrée)."),
                sugAdmin("Ajouter un lieu de ronde", "quetes lieu ajouter ", "Lieu à ta position : ajoute son nom."),
                exeAdmin("Lieux de ronde", "quetes lieu liste", "Château et lieux de ronde enregistrés."),
                exeAdmin("Recharger les quêtes", "quetes recharger", "Relit config/citizenquetes/*.json.")));
        l.add(new Section("Mondes", "minecraft:grass_block", "citizenmondes", false,
                "Les différents mondes du royaume.",
                exe("Liste des mondes", "mondes liste", "Les mondes ouverts."),
                sug("Aller dans un monde", "mondes aller ", "Ajoute le nom du monde."),
                exe("Retour au spawn", "mondes spawn", "Retourner au point d'apparition du monde."),
                sug("Infos d'un monde", "mondes info ", "Ajoute le nom du monde."),
                exe("Aide", "mondes aide", "Toutes les commandes des mondes."),
                sugAdmin("Créer un monde", "mondes creer ", "Nom puis type (ex. normal)."),
                sugAdmin("Importer un monde", "mondes importer ", "Nom du dossier du monde."),
                sugAdmin("Charger / décharger", "mondes charger ", "Ou /mondes decharger <nom>."),
                sugAdmin("Téléporter un joueur", "mondes tp ", "Joueur puis monde."),
                exeAdmin("Définir le spawn ici", "mondes setspawn", "Le spawn du monde devient ta position."),
                sugAdmin("Règles / mode / accès", "mondes regle ", "Aussi : /mondes mode, /mondes acces."),
                sugAdmin("Supprimer un monde", "mondes supprimer ", "Demande une confirmation.")));
        l.add(new Section("Éclipses", "minecraft:clock", "citizeneclipse", false,
                "Au moins une éclipse par semaine : les créatures se multiplient. Ne regarde pas le soleil sans casque adapté !",
                exe("Prochaine éclipse", "eclipse prochaine", "Quand aura lieu la prochaine éclipse."),
                exe("Calendrier", "eclipse calendrier", "Lien vers le calendrier des éclipses."),
                exeAdmin("Éclipses prévues", "eclipse liste", "Toutes les éclipses programmées."),
                exeAdmin("Statut", "eclipse statut", "Éclipse en cours, vagues, moines."),
                exeAdmin("Lancer une éclipse", "eclipse lancer", "Déclencher une éclipse maintenant."),
                exeAdmin("Arrêter l'éclipse", "eclipse arreter", "Interrompre l'éclipse en cours."),
                sugAdmin("Planifier", "eclipse planifier ", "Date et heure de l'éclipse."),
                sugAdmin("Déplacer / annuler", "eclipse deplacer ", "Ou /eclipse annuler <id>."),
                exeAdmin("Faire venir le Grand Moine", "eclipse moine", "Pendant une éclipse uniquement."),
                exeAdmin("Nouvelle vague", "eclipse vague", "Pendant une éclipse."),
                exeAdmin("Recharger", "eclipse recharger", "Relit la configuration des éclipses.")));
        l.add(new Section("Vote", "minecraft:emerald", "citizenvote", false,
                "Vote pour le serveur sur les sites de classement et reçois une récompense en PO.",
                exe("Voter", "vote", "Liens des sites de vote."),
                exe("Vérifier mes votes", "vote verifier", "Récupérer les récompenses de tes votes."),
                exe("Meilleurs voteurs", "vote top", "Classement du mois."),
                exe("Mes statistiques", "vote stats", "Tes votes."),
                sugAdmin("Administration du vote", "vote admin ", "Sites, récompenses, Discord, diagnostic…")));
        l.add(new Section("Chat vocal", "minecraft:note_block", "citizenvoice", false,
                "Chat vocal de proximité : sur PC avec le mod, sur Xbox ou téléphone avec la page web.",
                exe("Rejoindre le chat vocal", "voix", "Le lien de la page et ton code personnel."),
                exeAdmin("Statut", "voix statut", "Qui est connecté au chat vocal."),
                exeAdmin("Codes", "voix codes", "Codes de connexion des joueurs."),
                sugAdmin("Code d'un joueur", "voix code ", "Ajoute le joueur."),
                sugAdmin("Déconnecter un joueur", "voix deconnecter ", "Ajoute le joueur."),
                exeAdmin("Recharger", "voix recharger", "Relit la configuration du chat vocal.")));
        l.add(new Section("Boutique", "minecraft:chest", "citizenboutique", false,
                "La boutique du royaume (touche F6).",
                exe("Ouvrir la boutique", "boutique", "Voir les offres."),
                exeAdmin("Vérifier les paiements", "boutique paypal verifier", "Relance la vérification PayPal."),
                exeAdmin("Recharger", "boutique recharger", "Relit les offres de la boutique."),
                sugAdmin("Ouvrir pour un joueur", "boutique ouvrir ", "Ajoute le joueur (PNJ marchand, bloc de commande).")));
        l.add(new Section("Affiches", "minecraft:painting", "citizenaffiches", false,
                "Pose une affiche sur un mur : regarde-la pour l'afficher en grand, recule pour la ranger.",
                exe("Images disponibles", "images liste", "Les images importées sur le site des affiches."),
                exe("Importer une image", "images import", "Lien vers le site d'import."),
                sug("Mettre une image", "affiche image ", "Regarde ton affiche puis ajoute le nom de l'image."),
                exe("Effacer l'affiche", "affiche effacer", "Regarde l'affiche à effacer."),
                exe("Infos de l'affiche", "affiche info", "Regarde une affiche."),
                sugAdmin("Supprimer une image", "images supprimer ", "Ajoute le nom de l'image."),
                sugAdmin("Donner des affiches", "affiche donner ", "Joueur puis quantité.")));
        l.add(new Section("Interface", "minecraft:item_frame", "citizeninterface", false,
                "Ton HUD médiéval : vie, faim et armure façon royaume.",
                cli("Aide de l'interface", "interface", "Les réglages disponibles."),
                cli("HUD médiéval", "interface medieval", "Active le HUD médiéval."),
                cli("HUD classique", "interface classique", "Revient au HUD Minecraft."),
                cli("Valeurs chiffrées", "interface chiffres", "Affiche / masque les chiffres."),
                cli("Chiffres romains", "interface romains", "Affiche / masque les chiffres romains."),
                cli("Traînée de dégâts", "interface degats", "Active / désactive l'effet de dégâts.")));
        l.add(new Section("Contacter le staff", "minecraft:bell", "citizenadmin", false,
                "Un souci, une question, un joueur qui triche ? Ouvre un ticket : le staff te répondra.",
                sug("Ouvrir un ticket", "ticket ", "Écris ton message puis valide avec Entrée.")));
        l.add(new Section("Chasse & pêche", "minecraft:iron_sword", "citizenchasse", false,
                "Les bêtes tuées laissent une carcasse : transporte-la avec la touche Alt, puis vide-la et découpe-la sur une table de boucher avec un couteau. Plus la bête est lourde, plus elle donne de viande. Pêche au filet ou sur supports de canne, poissons à tailler en filets. Pièges à lapin et filets demandent des appâts."));
        l.add(new Section("Menuiserie", "minecraft:oak_door", "citizenmenuiserie", false,
                "Portes à clé et clés : à confectionner UNIQUEMENT par le menuisier, sur l'établi de menuiserie. Chaque porte est livrée avec sa clé ; la machine à clés crée et duplique les clés (pour un employé par exemple). Il faut tenir la bonne clé en main pour ouvrir une porte à clé."));
        l.add(new Section("Fonderie", "minecraft:blast_furnace", "citizenfonderie", false,
                "Fours de forgeron pour fondre les minerais : four simple (2 minerais), four d'apprenti (4), four de maître forgeron (8)."));
        l.add(new Section("Artefacts", "minecraft:amethyst_shard", "citizenartefacts", false,
                "Un artefact agit tenu en main, en seconde main ou porté à la place du plastron. Vitae : cœurs doublés. Enec : vitesse 5 min (recharge 10 min). Suspendo : vol 1 min (recharge 3 min)."));
        l.add(new Section("Nouveautés de Minecraft", "minecraft:copper_bulb", "citizenbackport", false,
                "Le contenu des dernières mises à jour de Minecraft, ajouté au royaume tout en restant en 1.21.1."));
        l.add(new Section("Site du royaume", "minecraft:compass", CitizenHub.MODID, false,
                "Le site citizenrp.fr : lore, tutos des mods, recettes, whitelist et launcher.",
                exe("Ouvrir le site", "site", "Reçois dans le chat le lien cliquable vers le site du royaume.")));
        l.add(new Section("Danses", "minecraft:jukebox", CitizenHub.MODID, false,
                "Fais danser ton personnage, visible par tous les joueurs autour de toi. Pour t'arrêter, il te suffit d'avancer (ou de bouger).",
                exe("Gigue de taverne", "citizen danse gigue", "Les pieds qui frappent le plancher, poings sur les hanches."),
                exe("Ronde du royaume", "citizen danse ronde", "Bras levés, on tourne sur soi comme à la fête du village."),
                exe("Révérence de la cour", "citizen danse reverence", "Une révérence digne du château."),
                exe("Danse du dragon", "citizen danse dragon", "Bats des ailes comme un dragon !"),
                exe("Danse de la victoire", "citizen danse victoire", "Les poings levés, on saute de joie."),
                exe("Pas du barde", "citizen danse barde", "Balancement et moulinets de bras au son du luth."),
                exe("Applaudir", "citizen danse applaudir", "Applaudis un spectacle ou un discours."),
                exe("Arrêter de danser", "citizen danse stop", "Ou simplement : avance.")));

        // ------------------------------------------------------------ staff
        l.add(new Section("Administration", "minecraft:command_block", "citizenadmin", true,
                "Mode admin (créatif, invisible, TP), tickets, avertissements et anti-triche.",
                exeAdmin("Prendre son service", "cadmin on", "Active le mode admin."),
                exeAdmin("Quitter son service", "cadmin off", "Désactive le mode admin."),
                exeAdmin("Tickets", "cadmin tickets", "Tickets ouverts par les joueurs."),
                exeAdmin("Admins en service", "cadmin liste", "Qui est en service."),
                exeAdmin("Devenir invisible", "cadmin invisible", "Invisible pour les joueurs."),
                exeAdmin("Redevenir visible", "cadmin visible", "Visible à nouveau."),
                sugAdmin("Se téléporter à un joueur", "cadmin tp ", "Ajoute le joueur."),
                sugAdmin("Amener un joueur", "cadmin amener ", "Ajoute le joueur."),
                sugAdmin("Fiche d'un joueur", "cadmin info ", "Warns, historique, métier."),
                sugAdmin("Voir l'inventaire", "cadmin inv ", "Ajoute le joueur."),
                sugAdmin("Avertir", "cadmin warn ", "Joueur puis raison."),
                sugAdmin("Avertissements", "cadmin warns ", "Ajoute le joueur."),
                sugAdmin("Expulser", "cadmin kick ", "Joueur puis raison."),
                exeAdmin("Anti-triche", "cadmin anticheat", "Alertes et scores anti-triche."),
                sugAdmin("Donner le statut admin", "cadmin ajouter ", "Réservé aux OP.")));
        l.add(new Section("Joueurs (staff)", "minecraft:name_tag", "citizennoms", true,
                "Noms RP, fiche du Tab, auras et kit de bienvenue.",
                exeAdmin("Joueurs renommés", "nom liste", "Liste des noms RP."),
                sugAdmin("Changer le nom d'un joueur", "nom changer ", "Joueur puis nouveau nom."),
                sugAdmin("Rendre son pseudo", "nom retirer ", "Ajoute le joueur."),
                sugAdmin("Voir le nom d'un joueur", "nom voir ", "Ajoute le joueur."),
                exeAdmin("Fiche Tab", "citizentab voir", "Liaison avec le recensement et ligne du Tab."),
                sugAdmin("Donner une aura", "aura donner ", "Joueur puis couleur."),
                sugAdmin("Retirer une aura", "aura retirer ", "Ajoute le joueur."),
                exeAdmin("Auras actives", "aura liste", "Qui a une aura."),
                exeAdmin("Couleurs d'aura", "aura couleurs", "Couleurs disponibles."),
                exeAdmin("Retirer toutes les auras", "aura vider", "Efface toutes les auras."),
                exeAdmin("Kit de bienvenue : infos", "citizenstarter info", "Réglages du kit de bienvenue."),
                sugAdmin("Redonner le kit", "citizenstarter donner ", "Ajoute le joueur."),
                sugAdmin("Réinitialiser le kit", "citizenstarter reset ", "Ajoute le joueur.")));
        l.add(new Section("Vêtements (staff)", "minecraft:leather_helmet", "citizentailleur", true,
                "Zones de tailleur (sélection WorldEdit) où les joueurs peuvent se changer.",
                exeAdmin("Zones de tailleur", "tailleur zone liste", "Toutes les zones."),
                sugAdmin("Créer une zone", "tailleur zone creer ", "Sélectionne avec WorldEdit puis ajoute le nom."),
                sugAdmin("Supprimer une zone", "tailleur zone supprimer ", "Ajoute le nom."),
                sugAdmin("Retirer les vêtements", "tailleur retirer ", "Ajoute le joueur.")));
        l.add(new Section("Inventaires", "minecraft:ender_chest", "citizeninventaire", true,
                "Sauvegardes et restaurations des inventaires et coffres de l'Ender.",
                sugAdmin("Sauvegardes d'un joueur", "inventaire liste ", "Ajoute le joueur."),
                sugAdmin("Sauvegarder maintenant", "inventaire sauver ", "Ajoute le joueur."),
                sugAdmin("Restaurer", "inventaire restaurer ", "Joueur, sauvegarde puis tout / inventaire / ender / xp / position.")));
        l.add(new Section("Monde (staff)", "minecraft:filled_map", "citizenchunk", true,
                "Pré-génération des chunks, constructions automatiques, mécanisme céleste.",
                exeAdmin("Pré-génération : aide", "cchunk aide", "Toutes les commandes."),
                exeAdmin("Pré-génération : état", "cchunk etat", "Avancement."),
                sugAdmin("Lancer la pré-génération", "cchunk lancer ", "Rayon ou bordure."),
                exeAdmin("Pause", "cchunk pause", "Mettre en pause."),
                exeAdmin("Reprendre", "cchunk reprendre", "Reprendre."),
                exeAdmin("Arrêter", "cchunk arreter", "Arrêter la pré-génération."),
                exeAdmin("Constructions", "construction liste", "Bâtiments disponibles."),
                sugAdmin("Construire", "construction construire ", "Bâtiment puis coordonnées."),
                exeAdmin("Annuler la construction", "construction annuler", "Annule la dernière construction."),
                exeAdmin("Mécanisme céleste : statut", "crift status", "État de l'événement."),
                exeAdmin("Mécanisme céleste : lancer", "crift start", "Démarrer l'événement."),
                exeAdmin("Mécanisme céleste : arrêter", "crift stop", "Arrêter l'événement."),
                exeAdmin("Créer le mécanisme ici", "crift spawn", "Au-dessus de toi.")));
        l.add(new Section("Statues guides", "minecraft:armor_stand", "citizenstatues", true,
                "Statues qui guident et téléportent les joueurs.",
                exeAdmin("Liste des statues", "citizenstatues list", "Toutes les statues."),
                exeAdmin("Catalogue des destinations", "citizenstatues catalog-list", "Destinations disponibles."),
                sugAdmin("Commandes des statues", "citizenstatues ", "summon, move, rename, destination…")));
        l.add(new Section("Discord & serveur", "minecraft:lectern", "citizendiscord", true,
                "Whitelist liée au rôle Aventurier, joueurs console, journaux d'erreurs.",
                exeAdmin("Discord : statut", "cdiscord statut", "Connexion du bot."),
                exeAdmin("Synchroniser la whitelist", "cdiscord sync", "Relit les rôles Discord."),
                exeAdmin("Whitelist", "cdiscord whitelist liste", "Joueurs autorisés."),
                sugAdmin("Ajouter à la whitelist", "cdiscord whitelist ajouter ", "Ajoute le joueur."),
                exeAdmin("Recharger Discord", "cdiscord reload", "Relit la configuration."),
                exeAdmin("Joueurs console : statut", "citizenbedrock statut", "État du pont Xbox (Geyser)."),
                exeAdmin("Relancer le pont Xbox", "citizenbedrock relancer", "Redémarre Geyser + ViaProxy."),
                exeAdmin("Journaux d'erreurs", "citizenlogs status", "Envoi des erreurs sur GitHub."),
                exeAdmin("Envoyer les erreurs", "citizenlogs flush", "Envoie maintenant.")));
        l.add(new Section("Cinématiques", "minecraft:ender_eye", "", true,
                "Lancer une vidéo pour tous les joueurs connectés.",
                sugAdmin("Lancer une cinématique", "cinematique ", "Pré-remplit la commande : ajoute le lien ou le nom de la vidéo.")));
        l.add(new Section("Horaires du serveur", "minecraft:bell", "", true,
                "Horaires d'ouverture, whitelist automatique et MOTD.",
                exeAdmin("Horaires", "horaires", "Voir et modifier les horaires d'ouverture.")));
        l.add(new Section("Parchemin Citizen", "minecraft:writable_book", "", true,
                "Réglages de ce parchemin (fichier config/citizen/citizen_hub.json).",
                exeAdmin("Recharger le parchemin", "citizen reload", "Relire le fichier de configuration sans redémarrer.")));
        return d;
    }
}
