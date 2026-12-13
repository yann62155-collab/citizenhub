package fr.citizen.hub.client;

import fr.citizen.hub.CitizenHub;
import fr.citizen.hub.network.CloseHubPayload;
import fr.citizen.hub.network.OpenHubPayload;
import fr.citizen.hub.network.RunEntryPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Le parchemin /citizen.
 * En haut : barre de recherche (toujours active, il suffit de taper).
 * À gauche : les registres (modules), ceux du staff à part. À droite : les commandes en fiches.
 */
public class HubScreen extends Screen {
    private static final ResourceLocation BG =
            ResourceLocation.fromNamespaceAndPath(CitizenHub.MODID, "textures/gui/parchemin.png");

    // Palette Citizen : encre brune, rouge sombre, or ancien
    private static final int INK = 0xFF3B2A1A;
    private static final int INK_LIGHT = 0xFF6B5A44;
    private static final int INK_FADED = 0xFF9C8B72;
    private static final int RED = 0xFF7A1A12;
    private static final int GOLD = 0xFFB08D3C;
    private static final int CARD = 0x143B2A1A;
    private static final int HOVER = 0x307A1A12;
    private static final int SELECTED = 0x457A1A12;
    private static final int FIELD = 0x223B2A1A;

    private static final int ROLL = 22;      // hauteur des rouleaux dans la texture (sur 256)
    private static final int BORDER_X = 24;  // bordure dorée intérieure dans la texture (x, sur 256)
    private static final int BORDER_Y = 10;  // idem, distance depuis le rouleau (y, dans le corps de 212 px)
    private static final int PAD = 6;        // marge de texte à l'intérieur de la bordure
    private static final int SCROLLBAR = 6;  // place réservée à la barre de défilement
    private static final int ROW_H = 18;     // hauteur d'une ligne de la colonne des registres
    private static final int FIELD_H = 14;   // hauteur de la barre de recherche
    private static final int MAX_QUERY = 40;

    private final OpenHubPayload data;
    private final List<ItemStack> icons = new ArrayList<>();
    /** Texte cherchable (sans accents, minuscules) de chaque section et de chacune de ses entrées. */
    private final List<String> sectionText = new ArrayList<>();
    private final List<List<String>> entryText = new ArrayList<>();

    private String query = "";
    private int selected = -1;
    private int sectionScroll = 0;
    private double scroll = 0;
    private int contentHeight = 0;
    private int cursor = -1; // fiche choisie au clavier (index dans rows)

    // Géométrie calculée dans init()
    private int px, py, pw, ph, rollH;
    private int innerX, innerY, innerR, innerB;
    private int fieldY, listTop, listBottom, leftW, rightX, rightR;

    /** Colonne de gauche : une section, ou le titre du groupe staff. */
    private record LeftRow(int section, String header) {}

    private final List<LeftRow> left = new ArrayList<>();

    private enum Kind { TITLE, TEXT, DIVIDER, GROUP, ENTRY, LINK, EMPTY }

    /** Une ligne du panneau de droite, mise en page une fois (pas à chaque image). */
    private static final class Row {
        final Kind kind;
        final int section;
        final OpenHubPayload.Entry entry;
        final List<FormattedCharSequence> lines;
        final List<FormattedCharSequence> desc;
        final int h;

        Row(Kind kind, int section, OpenHubPayload.Entry entry, List<FormattedCharSequence> lines,
            List<FormattedCharSequence> desc, int h) {
            this.kind = kind; this.section = section; this.entry = entry; this.lines = lines; this.desc = desc; this.h = h;
        }

        boolean clickable() { return kind == Kind.ENTRY || kind == Kind.LINK; }
    }

    private final List<Row> rows = new ArrayList<>();
    private int[] matchCount = new int[0];

    private record Hit(int x, int y, int w, int h, int row) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private final List<Hit> hits = new ArrayList<>();
    private int clearX = -1; // bouton ✕ de la recherche

    public HubScreen(OpenHubPayload received) {
        super(Component.literal(received.titre()));
        this.data = withClientCommands(received);
        for (OpenHubPayload.Section s : data.sections()) {
            ResourceLocation id = ResourceLocation.tryParse(s.icone());
            ItemStack stack = id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
            icons.add(stack.isEmpty() ? new ItemStack(Items.PAPER) : stack);
            sectionText.add(norm(s.nom() + " " + s.description()));
            List<String> et = new ArrayList<>();
            for (OpenHubPayload.Entry e : s.entrees()) {
                et.add(norm(s.nom() + " " + e.nom() + " " + e.description() + " /" + e.commande()));
            }
            entryText.add(et);
        }
        // Registres des joueurs d'abord, ceux du staff ensuite sous leur propre titre.
        for (int i = 0; i < data.sections().size(); i++) if (!data.sections().get(i).admin()) left.add(new LeftRow(i, null));
        boolean header = false;
        for (int i = 0; i < data.sections().size(); i++) {
            if (!data.sections().get(i).admin()) continue;
            if (!header) { left.add(new LeftRow(-1, "Staff")); header = true; }
            left.add(new LeftRow(i, null));
        }
        for (LeftRow r : left) if (r.section() >= 0) { selected = r.section(); break; }
    }

    /**
     * Les commandes "côté joueur" (ex. /interface de Citizen Interface) n'existent que sur le PC du joueur :
     * on ne garde que celles que ce PC connaît vraiment.
     */
    private static OpenHubPayload withClientCommands(OpenHubPayload p) {
        List<OpenHubPayload.Section> out = new ArrayList<>();
        for (OpenHubPayload.Section s : p.sections()) {
            List<OpenHubPayload.Entry> entries = new ArrayList<>();
            boolean hadClient = false;
            for (OpenHubPayload.Entry e : s.entrees()) {
                if (e.client()) {
                    hadClient = true;
                    if (!clientCommandExists(e.commande())) continue;
                }
                entries.add(e);
            }
            if (entries.isEmpty() && hadClient && s.entrees().stream().allMatch(OpenHubPayload.Entry::client)) continue;
            out.add(new OpenHubPayload.Section(s.nom(), s.icone(), s.description(), s.admin(), entries));
        }
        return new OpenHubPayload(p.titre(), out);
    }

    private static boolean clientCommandExists(String cmd) {
        try {
            String root = cmd.trim().split(" ")[0];
            var dispatcher = net.neoforged.neoforge.client.ClientCommandHandler.getDispatcher();
            return dispatcher != null && dispatcher.getRoot().getChild(root) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    protected void init() {
        pw = Math.min(width - 16, 440);
        ph = Math.min(height - 12, 270);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        rollH = Mth.clamp(Math.round(ph * ROLL / 256f), 14, 22);

        // Les marges suivent la bordure dorée de la texture, quelle que soit la taille du parchemin.
        float sx = pw / 256f;
        float sy = (ph - 2 * rollH) / (float) (256 - 2 * ROLL);
        innerX = px + Math.round(BORDER_X * sx) + PAD;
        innerR = px + pw - Math.round(BORDER_X * sx) - PAD;
        innerY = py + rollH + Math.round(BORDER_Y * sy) + PAD;
        innerB = py + ph - rollH - Math.round(BORDER_Y * sy) - PAD;
        fieldY = innerY + 15;
        listTop = fieldY + FIELD_H + 6;
        listBottom = innerB - 12;
        leftW = Math.max(74, Math.min(118, (innerR - innerX) / 3));
        rightX = innerX + leftW + 10;
        rightR = innerR - SCROLLBAR;
        rebuild(false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ recherche

    /** Sans accents et en minuscules : « éclipse » se trouve en tapant « eclipse ». */
    private static String norm(String s) {
        String n = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        return n.toLowerCase(Locale.ROOT);
    }

    private String[] tokens() {
        String q = norm(query).trim();
        return q.isEmpty() ? new String[0] : q.split("\\s+");
    }

    private static boolean matches(String text, String[] tokens) {
        for (String t : tokens) if (!text.contains(t)) return false;
        return true;
    }

    /** 0 = le nom commence par la recherche, 1 = le nom la contient, 2 = trouvée ailleurs (description…). */
    private int score(OpenHubPayload.Entry e, String[] tokens) {
        String name = norm(e.nom());
        String cmd = norm(e.commande());
        String first = tokens[0].startsWith("/") ? tokens[0].substring(1) : tokens[0];
        if (name.startsWith(first) || cmd.startsWith(first)) return 0;
        for (String t : tokens) if (!name.contains(t) && !cmd.contains(t)) return 2;
        return 1;
    }

    private void setQuery(String q) {
        if (q.length() > MAX_QUERY) q = q.substring(0, MAX_QUERY);
        if (q.equals(query)) return;
        query = q;
        rebuild(true);
    }

    // ------------------------------------------------------------------ mise en page du panneau de droite

    private void rebuild(boolean resetScroll) {
        rows.clear();
        int n = data.sections().size();
        matchCount = new int[n];
        if (resetScroll) scroll = 0;
        int w = rightR - rightX;
        String[] tokens = tokens();

        if (tokens.length > 0) buildResults(tokens, w);
        else if (selected >= 0 && selected < n) buildSection(selected, w);

        cursor = -1;
        if (tokens.length > 0) {
            // Entrée lance directement le meilleur résultat.
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).clickable()) { cursor = i; break; }
        }
        int total = 0;
        for (Row r : rows) total += r.h;
        contentHeight = total;
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    private void buildSection(int si, int w) {
        OpenHubPayload.Section s = data.sections().get(si);
        int staffW = s.admin() ? font.width("Staff") + 10 : 0;
        List<FormattedCharSequence> head = font.split(Component.literal(s.nom()).withStyle(ChatFormatting.BOLD), w - staffW);
        rows.add(new Row(Kind.TITLE, si, null, head, List.of(), head.size() * 10 + 3));
        if (!s.description().isEmpty()) {
            List<FormattedCharSequence> d = font.split(Component.literal(s.description()), w);
            rows.add(new Row(Kind.TEXT, si, null, d, List.of(), d.size() * 10 + 5));
        }
        if (s.entrees().isEmpty()) {
            List<FormattedCharSequence> d = font.split(Component.literal(
                    "Ce registre n'a pas de commande : il se découvre en jeu.").withStyle(ChatFormatting.ITALIC), w);
            rows.add(new Row(Kind.EMPTY, si, null, d, List.of(), d.size() * 10 + 4));
            return;
        }
        // Commandes des joueurs, puis (pour le staff seulement) celles qui lui sont réservées.
        for (OpenHubPayload.Entry e : s.entrees()) if (!e.admin() || s.admin()) rows.add(entryRow(si, e, w, false));
        if (!s.admin() && s.entrees().stream().anyMatch(OpenHubPayload.Entry::admin)) {
            rows.add(new Row(Kind.DIVIDER, si, null, List.of(), List.of(), 16));
            for (OpenHubPayload.Entry e : s.entrees()) if (e.admin()) rows.add(entryRow(si, e, w, false));
        }
    }

    private void buildResults(String[] tokens, int w) {
        int n = data.sections().size();
        record Match(int section, OpenHubPayload.Entry entry, int score, int order) {}
        List<Match> found = new ArrayList<>();
        List<Integer> sectionHits = new ArrayList<>();
        int order = 0;
        for (int si = 0; si < n; si++) {
            OpenHubPayload.Section s = data.sections().get(si);
            if (matches(sectionText.get(si), tokens)) sectionHits.add(si);
            for (int ei = 0; ei < s.entrees().size(); ei++) {
                if (matches(entryText.get(si).get(ei), tokens)) {
                    OpenHubPayload.Entry e = s.entrees().get(ei);
                    found.add(new Match(si, e, score(e, tokens), order++));
                    matchCount[si]++;
                }
            }
            if (matchCount[si] == 0 && sectionHits.contains(si)) matchCount[si] = 1;
        }

        int total = found.size();
        String label = total == 0 && sectionHits.isEmpty()
                ? "Aucun résultat"
                : total + (total > 1 ? " commandes trouvées" : " commande trouvée");
        List<FormattedCharSequence> head = font.split(Component.literal(label).withStyle(ChatFormatting.BOLD), w);
        rows.add(new Row(Kind.TITLE, -1, null, head, List.of(), head.size() * 10 + 4));

        if (total == 0 && sectionHits.isEmpty()) {
            List<FormattedCharSequence> d = font.split(Component.literal(
                    "Rien ne correspond à « " + query.trim() + " ». Essaie un autre mot : banque, hibou, guilde, danse…")
                    .withStyle(ChatFormatting.ITALIC), w);
            rows.add(new Row(Kind.EMPTY, -1, null, d, List.of(), d.size() * 10 + 4));
            return;
        }

        // Registres dont le nom correspond : un clic les ouvre.
        for (int si : sectionHits) {
            List<FormattedCharSequence> l = font.split(
                    Component.literal(data.sections().get(si).nom()).withStyle(ChatFormatting.BOLD), w - 40);
            rows.add(new Row(Kind.LINK, si, null, l, List.of(), Math.max(20, l.size() * 10 + 10)));
        }

        // Commandes regroupées par registre, le registre le plus pertinent en premier.
        found.sort(Comparator.comparingInt(Match::score).thenComparingInt(Match::order));
        List<Integer> groups = new ArrayList<>();
        for (Match m : found) if (!groups.contains(m.section())) groups.add(m.section());
        for (int si : groups) {
            List<FormattedCharSequence> g = font.split(Component.literal(data.sections().get(si).nom()), w - 20);
            rows.add(new Row(Kind.GROUP, si, null, g, List.of(), g.size() * 10 + 8));
            for (Match m : found) if (m.section() == si) rows.add(entryRow(si, m.entry(), w, true));
        }
    }

    private Row entryRow(int si, OpenHubPayload.Entry e, int w, boolean tagStaff) {
        int tagW = tagStaff && e.admin() ? font.width("staff") + 6 : 0;
        List<FormattedCharSequence> name = font.split(
                Component.literal(e.nom()).withStyle(ChatFormatting.BOLD), Math.max(20, w - 22 - tagW));
        List<FormattedCharSequence> desc = e.description().isEmpty()
                ? List.of() : font.split(Component.literal(e.description()), w - 14);
        int h = 4 + name.size() * 10 + 10 + desc.size() * 10 + 4 + 3;
        return new Row(Kind.ENTRY, si, e, name, desc, h);
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (listBottom - listTop));
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // fond flouté vanilla
        drawParchment(g);

        // Titre + filet doré
        int cx = px + pw / 2;
        String titleTxt = fit(data.titre(), innerR - innerX, true);
        Component title = Component.literal(titleTxt).withStyle(ChatFormatting.BOLD);
        int tw = font.width(title);
        g.drawString(font, title, cx - tw / 2, innerY, RED, false);
        g.fill(Math.max(innerX, cx - tw / 2 - 18), innerY + 11, Math.min(innerR, cx + tw / 2 + 18), innerY + 12, GOLD);
        g.fill(cx - 2, innerY + 10, cx + 2, innerY + 13, RED);

        if (data.sections().isEmpty()) {
            int ny = py + ph / 2 - 5;
            for (FormattedCharSequence line : font.split(
                    Component.literal("Aucun module Citizen n'est disponible pour toi."), innerR - innerX)) {
                g.drawString(font, line, cx - font.width(line) / 2, ny, INK_LIGHT, false);
                ny += 10;
            }
            drawFooter(g, false);
            return;
        }

        drawSearch(g, mouseX, mouseY);
        drawSections(g, mouseX, mouseY);
        g.fill(rightX - 6, listTop, rightX - 5, listBottom, GOLD); // séparateur
        drawRows(g, mouseX, mouseY);
        drawFooter(g, true);
    }

    private void drawParchment(GuiGraphics g) {
        // Rouleau haut, corps étiré, rouleau bas : les rouleaux gardent leur forme quelle que soit la taille.
        int bodyTop = py + rollH;
        int bodyBottom = py + ph - rollH;
        g.blit(BG, px, py, pw, rollH, 0f, 0f, 256, ROLL, 256, 256);
        g.blit(BG, px, bodyTop, pw, bodyBottom - bodyTop, 0f, (float) ROLL, 256, 256 - 2 * ROLL, 256, 256);
        g.blit(BG, px, bodyBottom, pw, rollH, 0f, (float) (256 - ROLL), 256, ROLL, 256, 256);
    }

    private void drawSearch(GuiGraphics g, int mouseX, int mouseY) {
        int x0 = innerX, x1 = innerR, y0 = fieldY, y1 = fieldY + FIELD_H;
        boolean active = !query.isEmpty();
        g.fill(x0, y0, x1, y1, FIELD);
        int border = active ? GOLD : INK_FADED;
        g.fill(x0, y0, x1, y0 + 1, border);
        g.fill(x0, y1 - 1, x1, y1, border);
        g.fill(x0, y0, x0 + 1, y1, border);
        g.fill(x1 - 1, y0, x1, y1, border);

        // Longue-vue en guise de loupe
        g.pose().pushPose();
        g.pose().translate(x0 + 2, y0 + 1, 0);
        g.pose().scale(0.75f, 0.75f, 1f);
        g.renderItem(new ItemStack(Items.SPYGLASS), 0, 0);
        g.pose().popPose();

        int tx = x0 + 17;
        int ty = y0 + 3;
        int maxW = x1 - tx - 14;
        boolean caretOn = (Util.getMillis() / 500) % 2 == 0;
        if (!active) {
            g.drawString(font, Component.literal(fit("Rechercher une commande, un registre… (tape directement)", maxW, false))
                    .withStyle(ChatFormatting.ITALIC), tx, ty, INK_FADED, false);
            if (caretOn) g.fill(tx - 1, y0 + 2, tx, y1 - 2, INK);
            clearX = -1;
        } else {
            String shown = query;
            while (font.width(shown) > maxW && shown.length() > 1) shown = shown.substring(1); // on garde la fin
            g.drawString(font, shown, tx, ty, INK, false);
            if (caretOn) {
                int cx = tx + font.width(shown) + 1;
                g.fill(cx, y0 + 2, cx + 1, y1 - 2, INK);
            }
            clearX = x1 - 11;
            boolean hov = mouseX >= clearX && mouseX < x1 && mouseY >= y0 && mouseY < y1;
            g.drawString(font, "✕", clearX + 1, ty, hov ? RED : INK_LIGHT, false);
        }
    }

    private int visibleLeftRows() {
        return Math.max(1, (listBottom - listTop) / ROW_H);
    }

    private void drawSections(GuiGraphics g, int mouseX, int mouseY) {
        int rowsN = visibleLeftRows();
        int n = left.size();
        sectionScroll = Mth.clamp(sectionScroll, 0, Math.max(0, n - rowsN));
        boolean searching = !query.isEmpty();
        int y = listTop;
        for (int i = sectionScroll; i < n && i < sectionScroll + rowsN; i++) {
            LeftRow r = left.get(i);
            if (r.header() != null) {
                // Titre du groupe staff : filet doré + libellé
                String h = "✦ " + r.header() + " ✦";
                int hw = font.width(h);
                int mid = innerX + leftW / 2;
                g.fill(innerX, y + ROW_H / 2, mid - hw / 2 - 3, y + ROW_H / 2 + 1, GOLD);
                g.fill(mid + hw / 2 + 3, y + ROW_H / 2, innerX + leftW, y + ROW_H / 2 + 1, GOLD);
                g.drawString(font, h, mid - hw / 2, y + 5, GOLD, false);
                y += ROW_H;
                continue;
            }
            int si = r.section();
            OpenHubPayload.Section s = data.sections().get(si);
            boolean hover = mouseX >= innerX - 2 && mouseX < innerX + leftW && mouseY >= y && mouseY < y + ROW_H;
            boolean isSel = !searching && si == selected;
            if (isSel) {
                g.fill(innerX - 2, y, innerX + leftW, y + ROW_H, SELECTED);
                g.fill(innerX - 2, y, innerX - 1, y + ROW_H, RED);
            } else if (hover) {
                g.fill(innerX - 2, y, innerX + leftW, y + ROW_H, HOVER);
            }

            boolean dim = searching && matchCount[si] == 0;
            g.pose().pushPose();
            g.pose().translate(innerX + 1, y + 2, 0);
            g.pose().scale(0.875f, 0.875f, 1f);
            g.renderItem(icons.get(si), 0, 0);
            g.pose().popPose();

            // Pastille : nombre de commandes (ou de résultats pendant une recherche)
            int count = searching ? matchCount[si] : s.entrees().size();
            String badge = count > 0 ? String.valueOf(count) : "";
            int bw = badge.isEmpty() ? 0 : font.width(badge) + 4;
            int nameMax = leftW - 19 - bw - (n > rowsN ? 6 : 0);
            int color = dim ? INK_FADED : (isSel ? RED : INK);
            g.drawString(font, fit(s.nom(), nameMax, false), innerX + 17, y + 5, color, false);
            if (!badge.isEmpty()) {
                int bx = innerX + leftW - bw - (n > rowsN ? 6 : 1);
                g.fill(bx, y + 4, bx + bw, y + 14, dim ? 0x203B2A1A : (searching ? 0x55B08D3C : 0x283B2A1A));
                g.drawString(font, badge, bx + 2, y + 5, dim ? INK_FADED : (searching ? RED : INK_LIGHT), false);
            }
            y += ROW_H;
        }
        // Flèches dorées : il reste des registres au-dessus / en dessous (molette pour défiler)
        int ax = innerX + leftW - 5;
        if (sectionScroll > 0) g.drawString(font, "▲", ax, listTop + 1, GOLD, false);
        if (sectionScroll + rowsN < n) g.drawString(font, "▼", ax, listTop + Math.min(rowsN, n) * ROW_H - 9, GOLD, false);
    }

    private void drawRows(GuiGraphics g, int mouseX, int mouseY) {
        hits.clear();
        int top = listTop, bottom = listBottom;
        g.enableScissor(rightX - 4, top, rightR + 1, bottom);
        int y = top - (int) scroll;
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            boolean visible = y + r.h > top && y < bottom;
            if (visible) drawRow(g, r, i, y, mouseX, mouseY);
            y += r.h;
        }
        g.disableScissor();

        int max = maxScroll();
        if (max > 0) { // petite barre de défilement dorée
            int barH = Math.max(12, (bottom - top) * (bottom - top) / Math.max(1, contentHeight));
            int barY = top + (int) ((bottom - top - barH) * (scroll / max));
            g.fill(innerR - 2, top, innerR - 1, bottom, 0x40B08D3C);
            g.fill(innerR - 3, barY, innerR, barY + barH, GOLD);
        }
    }

    private void drawRow(GuiGraphics g, Row r, int index, int y, int mouseX, int mouseY) {
        int w = rightR - rightX;
        switch (r.kind) {
            case TITLE -> {
                int ly = y;
                for (FormattedCharSequence l : r.lines) { g.drawString(font, l, rightX, ly, RED, false); ly += 10; }
                if (r.section >= 0 && data.sections().get(r.section).admin()) {
                    int sw = font.width("Staff") + 6;
                    g.fill(rightR - sw, y - 1, rightR, y + 9, 0x55B08D3C);
                    g.drawString(font, "Staff", rightR - sw + 3, y, RED, false);
                }
            }
            case TEXT, EMPTY -> {
                int ly = y;
                for (FormattedCharSequence l : r.lines) { g.drawString(font, l, rightX, ly, INK_LIGHT, false); ly += 10; }
            }
            case DIVIDER -> {
                String t = "✦ Réservé au staff ✦";
                int tw = font.width(t);
                int mid = rightX + w / 2;
                int ly = y + 6;
                g.fill(rightX, ly + 4, mid - tw / 2 - 4, ly + 5, GOLD);
                g.fill(mid + tw / 2 + 4, ly + 4, rightR, ly + 5, GOLD);
                g.drawString(font, t, mid - tw / 2, ly, GOLD, false);
            }
            case GROUP -> {
                g.pose().pushPose();
                g.pose().translate(rightX, y + 1, 0);
                g.pose().scale(0.625f, 0.625f, 1f);
                g.renderItem(icons.get(r.section), 0, 0);
                g.pose().popPose();
                int ly = y + 2;
                for (FormattedCharSequence l : r.lines) { g.drawString(font, l, rightX + 13, ly, RED, false); ly += 10; }
                g.fill(rightX, ly, rightR, ly + 1, 0x60B08D3C);
            }
            case LINK -> {
                int h = r.h - 3;
                boolean hover = inRow(mouseX, mouseY, y, h);
                boolean active = hover || index == cursor;
                g.fill(rightX - 3, y, rightR, y + h, active ? HOVER : CARD);
                if (active) g.fill(rightX - 3, y, rightX - 2, y + h, RED);
                g.renderItem(icons.get(r.section), rightX, y + (h - 16) / 2);
                int ly = y + (h - r.lines.size() * 10) / 2 + 1;
                for (FormattedCharSequence l : r.lines) { g.drawString(font, l, rightX + 20, ly, active ? RED : INK, false); ly += 10; }
                String open = "ouvrir ›";
                g.drawString(font, open, rightR - font.width(open) - 4, y + (h - 8) / 2, GOLD, false);
                addHit(y, h, index);
            }
            case ENTRY -> {
                int h = r.h - 3;
                OpenHubPayload.Entry e = r.entry;
                boolean hover = inRow(mouseX, mouseY, y, h);
                boolean active = hover || index == cursor;
                g.fill(rightX - 3, y, rightR, y + h, active ? HOVER : CARD);
                if (active) g.fill(rightX - 3, y, rightX - 2, y + h, RED);

                int ly = y + 4;
                for (FormattedCharSequence l : r.lines) { g.drawString(font, l, rightX + 2, ly, active ? RED : INK, false); ly += 10; }

                // À droite : ▶ = s'exécute au clic, ✎ = à compléter dans le chat
                String act = e.suggerer() ? "✎" : "▶";
                g.drawString(font, act, rightR - font.width(act) - 4, y + 4, e.suggerer() ? GOLD : (active ? RED : INK_LIGHT), false);
                int tagEnd = rightR - font.width(act) - 8;
                if (!query.isEmpty() && e.admin()) {
                    int sw = font.width("staff") + 4;
                    g.fill(tagEnd - sw, y + 3, tagEnd, y + 13, 0x55B08D3C);
                    g.drawString(font, "staff", tagEnd - sw + 2, y + 4, RED, false);
                }

                g.drawString(font, fit("/" + e.commande().trim(), w - 14, false), rightX + 10, ly, GOLD, false);
                ly += 10;
                for (FormattedCharSequence l : r.desc) { g.drawString(font, l, rightX + 10, ly, INK_LIGHT, false); ly += 10; }
                addHit(y, h, index);
            }
        }
    }

    private boolean inRow(int mouseX, int mouseY, int y, int h) {
        return mouseX >= rightX - 3 && mouseX < rightR && mouseY >= Math.max(y, listTop)
                && mouseY < Math.min(y + h, listBottom);
    }

    private void addHit(int y, int h, int index) {
        int y0 = Math.max(y, listTop), y1 = Math.min(y + h, listBottom);
        if (y1 > y0) hits.add(new Hit(rightX - 3, y0, rightR - rightX + 3, y1 - y0, index));
    }

    private void drawFooter(GuiGraphics g, boolean full) {
        String txt = full
                ? "Tape pour chercher • ↑↓ choisir • Entrée valider • ▶ lancer • ✎ à compléter • Échap ranger"
                : "Échap pour ranger le parchemin";
        txt = fit(txt, innerR - innerX, false);
        g.drawString(font, Component.literal(txt).withStyle(ChatFormatting.ITALIC),
                px + pw / 2 - font.width(txt) / 2, innerB - 8, INK_LIGHT, false);
    }

    /** Coupe un texte trop long avec « … » pour qu'il ne sorte jamais du parchemin. */
    private String fit(String text, int maxWidth, boolean bold) {
        if (maxWidth <= 0) return "";
        if (width(text, bold) <= maxWidth) return text;
        String cut = text;
        while (!cut.isEmpty()) {
            cut = cut.substring(0, cut.length() - 1);
            if (width(cut + "…", bold) <= maxWidth) return cut + "…";
        }
        return "";
    }

    private int width(String text, boolean bold) {
        return bold ? font.width(Component.literal(text).withStyle(ChatFormatting.BOLD)) : font.width(text);
    }

    // ------------------------------------------------------------------ interactions

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && !data.sections().isEmpty()) {
            // ✕ de la recherche
            if (clearX >= 0 && mouseX >= clearX && mouseX < innerR && mouseY >= fieldY && mouseY < fieldY + FIELD_H) {
                setQuery("");
                playPage();
                return true;
            }
            // Colonne des registres
            int y = listTop;
            int rowsN = visibleLeftRows();
            for (int i = sectionScroll; i < left.size() && i < sectionScroll + rowsN; i++) {
                LeftRow r = left.get(i);
                if (r.section() >= 0 && mouseX >= innerX - 2 && mouseX < innerX + leftW && mouseY >= y && mouseY < y + ROW_H) {
                    openSection(r.section());
                    return true;
                }
                y += ROW_H;
            }
            for (Hit h : hits) {
                if (h.contains(mouseX, mouseY)) {
                    activate(h.row());
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void openSection(int si) {
        boolean changed = si != selected || !query.isEmpty();
        selected = si;
        query = "";
        rebuild(true);
        ensureSectionVisible();
        if (changed) playPage();
    }

    private void ensureSectionVisible() {
        for (int i = 0; i < left.size(); i++) {
            if (left.get(i).section() != selected) continue;
            int rowsN = visibleLeftRows();
            if (i < sectionScroll) sectionScroll = i;
            else if (i >= sectionScroll + rowsN) sectionScroll = i - rowsN + 1;
            return;
        }
    }

    private void activate(int rowIndex) {
        if (rowIndex < 0 || rowIndex >= rows.size()) return;
        Row r = rows.get(rowIndex);
        if (r.kind == Kind.LINK) openSection(r.section);
        else if (r.kind == Kind.ENTRY) use(r.entry);
    }

    private void use(OpenHubPayload.Entry e) {
        playPage();
        if (e.suggerer()) {
            // Le joueur complète les arguments lui-même dans le chat.
            String cmd = e.commande();
            if (!cmd.endsWith(" ")) cmd = cmd + " ";
            minecraft.setScreen(new ChatScreen("/" + cmd));
        } else if (e.client()) {
            // Commande du mod installé sur ce PC (ex. /interface medieval)
            onClose();
            String cmd = e.commande().trim();
            boolean done = false;
            try {
                done = net.neoforged.neoforge.client.ClientCommandHandler.runCommand(cmd);
            } catch (Throwable ignored) {
            }
            if (!done && minecraft.player != null) minecraft.player.connection.sendCommand(cmd);
        } else {
            PacketDistributor.sendToServer(new RunEntryPayload(e.s(), e.e()));
            onClose();
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (mouseX < innerX + leftW) { // colonne des registres
            int max = Math.max(0, left.size() - visibleLeftRows());
            sectionScroll = Mth.clamp(sectionScroll - (int) Math.signum(scrollY), 0, max);
            return true;
        }
        scroll = Mth.clamp(scroll - scrollY * 14, 0, maxScroll());
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        // La recherche est toujours active : il suffit de taper.
        if (c >= ' ' && c != 127 && c != '§') {
            if (query.isEmpty() && c == ' ') return true;
            setQuery(query + c);
            return true;
        }
        return super.charTyped(c, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        switch (keyCode) {
            case GLFW.GLFW_KEY_ESCAPE -> {
                if (!query.isEmpty()) { setQuery(""); return true; } // 1er Échap : efface la recherche
                return super.keyPressed(keyCode, scanCode, modifiers);
            }
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (query.isEmpty()) return true;
                if (Screen.hasControlDown()) {
                    String q = query.stripTrailing();
                    int sp = q.lastIndexOf(' ');
                    setQuery(sp < 0 ? "" : q.substring(0, sp + 1));
                } else {
                    setQuery(query.substring(0, query.length() - 1));
                }
                return true;
            }
            case GLFW.GLFW_KEY_DELETE -> { setQuery(""); return true; }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                if (cursor >= 0) activate(cursor);
                return true;
            }
            case GLFW.GLFW_KEY_DOWN -> { moveCursor(1); return true; }
            case GLFW.GLFW_KEY_UP -> { moveCursor(-1); return true; }
            case GLFW.GLFW_KEY_TAB -> { cycleSection(Screen.hasShiftDown() ? -1 : 1); return true; }
            default -> {
                if (Screen.isPaste(keyCode) && minecraft != null) {
                    String clip = minecraft.keyboardHandler.getClipboard().replaceAll("[\\r\\n\\t§]", " ");
                    setQuery(query + clip);
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** Flèches : passe d'une fiche à l'autre et la garde visible. */
    private void moveCursor(int dir) {
        if (rows.isEmpty()) return;
        int i = cursor;
        for (int step = 0; step < rows.size(); step++) {
            i += dir;
            if (i < 0 || i >= rows.size()) return;
            if (rows.get(i).clickable()) break;
        }
        if (i < 0 || i >= rows.size() || !rows.get(i).clickable()) return;
        cursor = i;
        int y = 0;
        for (int k = 0; k < i; k++) y += rows.get(k).h;
        int h = rows.get(i).h, view = listBottom - listTop;
        if (y < scroll) scroll = y;
        else if (y + h > scroll + view) scroll = y + h - view;
        scroll = Mth.clamp(scroll, 0, maxScroll());
    }

    /** Tab / Maj+Tab : registre suivant / précédent. */
    private void cycleSection(int dir) {
        List<Integer> order = new ArrayList<>();
        for (LeftRow r : left) if (r.section() >= 0) order.add(r.section());
        if (order.isEmpty()) return;
        int at = order.indexOf(selected);
        int next = order.get(Math.floorMod((at < 0 ? 0 : at) + dir, order.size()));
        openSection(next);
    }

    private void playPage() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.BOOK_PAGE_TURN, 1.0f));
        }
    }

    /** Appelé dès que l'écran disparaît (Échap, autre menu, chat…) : on range le parchemin. */
    @Override
    public void removed() {
        super.removed();
        if (minecraft != null && minecraft.getConnection() != null) {
            PacketDistributor.sendToServer(CloseHubPayload.INSTANCE);
        }
    }
}
