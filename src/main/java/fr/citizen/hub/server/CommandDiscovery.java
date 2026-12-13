package fr.citizen.hub.server;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import fr.citizen.hub.CitizenHub;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModFileInfo;
import net.neoforged.neoforgespi.language.IModInfo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Découverte automatique : pour chaque mod Citizen installé, on retrouve les commandes qu'il a
 * enregistrées sur le serveur (en regardant à quel mod appartient le code de la commande) et on crée
 * une section du parchemin pour celles qui ne sont pas déjà dans citizen_hub.json.
 *
 * Résultat : un nouveau mod Citizen apparaît tout seul dans /citizen, sans rien configurer.
 */
public final class CommandDiscovery {
    private CommandDiscovery() {}

    private static final int MAX_ENTREES = 30;

    private static CommandDispatcher<CommandSourceStack> cachedFor;
    private static HubConfig.Data cachedCfg;
    private static List<HubConfig.Section> cached = List.of();

    /** Sections ajoutées automatiquement (mises en cache tant que les commandes et la config ne changent pas). */
    public static synchronized List<HubConfig.Section> sections(MinecraftServer server) {
        HubConfig.Data cfg = HubConfig.get();
        if (!cfg.decouverteAuto || server == null) return List.of();
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        if (dispatcher == cachedFor && cfg == cachedCfg) return cached;
        List<HubConfig.Section> result;
        try {
            result = discover(server, dispatcher, cfg);
        } catch (Throwable t) {
            CitizenHub.LOGGER.warn("[CitizenHub] Découverte automatique des commandes impossible : {}", t.toString());
            result = List.of();
        }
        cachedFor = dispatcher;
        cachedCfg = cfg;
        cached = result;
        return result;
    }

    public static synchronized void invalidate() {
        cachedFor = null;
    }

    private static List<HubConfig.Section> discover(MinecraftServer server, CommandDispatcher<CommandSourceStack> dispatcher,
                                                    HubConfig.Data cfg) {
        // Mods concernés : ID qui commence par "citizen" (sauf ce mod) + liste de la config.
        Set<String> citizenMods = new HashSet<>();
        Map<String, String> moduleToMod = new HashMap<>();
        for (IModFileInfo file : ModList.get().getModFiles()) {
            String module = moduleName(file);
            for (IModInfo mi : file.getMods()) {
                String id = mi.getModId();
                boolean citizen = (id.startsWith("citizen") && !id.equals(CitizenHub.MODID)) || cfg.modsCitizen.contains(id);
                if (citizen) {
                    citizenMods.add(id);
                    if (module != null) moduleToMod.putIfAbsent(module, id);
                }
            }
        }
        if (citizenMods.isEmpty()) return List.of();

        // Commandes déjà présentes dans le fichier : on ne les ajoute pas une deuxième fois.
        Set<String> covered = new HashSet<>();
        for (HubConfig.Section s : cfg.sections)
            for (HubConfig.Entree e : s.entrees) covered.add(firstWord(e.commande));
        for (String m : cfg.commandesMasquees) covered.add(m.trim().toLowerCase(Locale.ROOT));

        CommandSourceStack joueurSansDroit = server.createCommandSourceStack().withPermission(0);

        Map<String, HubConfig.Section> byMod = new LinkedHashMap<>();
        for (CommandNode<CommandSourceStack> root : dispatcher.getRoot().getChildren()) {
            if (!(root instanceof LiteralCommandNode<?>) || root.getRedirect() != null) continue;
            String name = root.getName();
            if (covered.contains(name.toLowerCase(Locale.ROOT))) continue;
            String mod = owner(root, moduleToMod, citizenMods);
            if (mod == null) continue;

            HubConfig.Section section = byMod.computeIfAbsent(mod, CommandDiscovery::newSection);
            addEntries(section, root, joueurSansDroit, cfg);
        }
        List<HubConfig.Section> out = new ArrayList<>();
        for (HubConfig.Section s : byMod.values()) {
            if (s.entrees.isEmpty()) continue;
            boolean allAdmin = s.entrees.stream().allMatch(e -> e.admin);
            s.admin = allAdmin;
            out.add(s);
        }
        if (!out.isEmpty()) {
            CitizenHub.LOGGER.info("[CitizenHub] Découverte automatique : {} section(s) ajoutée(s) ({})", out.size(),
                    String.join(", ", out.stream().map(s -> s.nom).toList()));
        }
        return out;
    }

    private static HubConfig.Section newSection(String modId) {
        String display = ModList.get().getModContainerById(modId)
                .map(c -> c.getModInfo().getDisplayName()).orElse(modId);
        String nom = display.replaceFirst("(?i)^citizen\\s*", "").trim();
        if (nom.isEmpty()) nom = display;
        HubConfig.Section s = new HubConfig.Section();
        s.nom = Character.toUpperCase(nom.charAt(0)) + nom.substring(1);
        s.icone = icon(modId);
        s.mod = ""; // affichée seulement si le joueur a au moins une commande utilisable
        s.description = "Commandes de " + display + ".";
        return s;
    }

    private static void addEntries(HubConfig.Section section, CommandNode<CommandSourceStack> root, CommandSourceStack noPerm,
                                   HubConfig.Data cfg) {
        String rootName = root.getName();
        boolean rootAdmin = !canUse(root, noPerm) || staffWord(rootName, cfg);
        boolean hasLiteral = false;
        if (root.getCommand() != null) {
            section.entrees.add(entry(pretty(rootName), rootName, true, rootAdmin));
        }
        for (CommandNode<CommandSourceStack> child : root.getChildren()) {
            if (section.entrees.size() >= MAX_ENTREES) break;
            if (!(child instanceof LiteralCommandNode<?>)) continue;
            hasLiteral = true;
            // Une sous-commande sans permission vanilla mais au nom "staff" (recharger, admin, donner…)
            // reste réservée au staff : beaucoup de mods vérifient les droits à l'intérieur de la commande.
            boolean admin = rootAdmin || !canUse(child, noPerm) || staffWord(child.getName(), cfg);
            boolean exec = child.getCommand() != null && child.getRedirect() == null;
            String cmd = rootName + " " + child.getName();
            section.entrees.add(entry(pretty(rootName) + " : " + child.getName(), cmd, exec, admin));
        }
        if (root.getCommand() == null && !hasLiteral) {
            section.entrees.add(entry(pretty(rootName), rootName, false, rootAdmin));
        }
    }

    private static HubConfig.Entree entry(String nom, String cmd, boolean exec, boolean admin) {
        HubConfig.Entree e = new HubConfig.Entree();
        e.nom = nom;
        e.commande = exec ? cmd : cmd + " ";
        e.mode = exec ? "executer" : "suggerer";
        e.admin = admin;
        e.description = exec ? "" : "À compléter dans le chat.";
        return e;
    }

    /** Vrai si le mot (nom de commande) désigne une action de staff : "admin", "recharger", "give"… */
    static boolean staffWord(String name, HubConfig.Data cfg) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.contains("admin") || n.contains("staff") || n.contains("debug")) return true;
        for (String m : cfg.motsAdmin) if (n.equals(m.trim().toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    private static boolean canUse(CommandNode<CommandSourceStack> node, CommandSourceStack src) {
        try {
            return node.canUse(src);
        } catch (Throwable t) {
            return false; // la condition demande un vrai joueur / un admin : considérée comme réservée au staff
        }
    }

    // ------------------------------------------------------------------ à quel mod appartient une commande ?

    private static String owner(CommandNode<CommandSourceStack> root, Map<String, String> moduleToMod, Set<String> citizenMods) {
        List<Class<?>> classes = new ArrayList<>();
        collect(root, classes, 0);
        for (Class<?> cls : classes) {
            String mod = modOf(cls, moduleToMod, citizenMods);
            if (mod != null) return mod;
        }
        return null;
    }

    /** Classes du code de la commande (exécution et conditions), en descendant dans l'arbre. */
    private static void collect(CommandNode<CommandSourceStack> node, List<Class<?>> out, int depth) {
        if (depth > 4 || out.size() > 12) return;
        Command<CommandSourceStack> cmd = node.getCommand();
        if (cmd != null) out.add(cmd.getClass());
        if (node.getRequirement() != null) out.add(node.getRequirement().getClass());
        for (CommandNode<CommandSourceStack> child : node.getChildren()) collect(child, out, depth + 1);
    }

    private static String modOf(Class<?> cls, Map<String, String> moduleToMod, Set<String> citizenMods) {
        Module module = cls.getModule();
        if (module != null && module.isNamed()) {
            String name = module.getName();
            String mod = moduleToMod.get(name);
            if (mod != null) return mod;
            for (String id : citizenMods) if (name.equalsIgnoreCase(id) || name.startsWith(id + ".")) return id;
            if (name.startsWith("minecraft") || name.startsWith("neoforge") || name.startsWith("java.")) return null;
        }
        // Dernier recours : le nom du paquet contient l'ID du mod (ex. fr.citizen.citizenvote…)
        String pkg = cls.getName().toLowerCase(Locale.ROOT);
        for (String id : citizenMods) if (pkg.contains(id)) return id;
        return null;
    }

    /** IModFileInfo#moduleName() lu par réflexion pour ne dépendre d'aucune version précise de FML. */
    private static String moduleName(IModFileInfo file) {
        try {
            Object o = file.getClass().getMethod("moduleName").invoke(file);
            return o == null ? null : o.toString();
        } catch (Throwable t) {
            return null;
        }
    }

    private static String icon(String modId) {
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if (id.getNamespace().equals(modId)) return id.toString();
        }
        return "minecraft:paper";
    }

    static String firstWord(String cmd) {
        String c = cmd == null ? "" : cmd.trim();
        int i = c.indexOf(' ');
        return (i < 0 ? c : c.substring(0, i)).toLowerCase(Locale.ROOT);
    }

    private static String pretty(String s) {
        return s.isEmpty() ? s : "/" + s;
    }
}
