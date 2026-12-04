package fr.citizen.hub.client;

import com.mojang.blaze3d.systems.RenderSystem;
import fr.citizen.hub.CitizenHub;
import fr.citizen.hub.network.CloseHubPayload;
import fr.citizen.hub.network.OpenHubPayload;
import fr.citizen.hub.network.RunEntryPayload;
import net.minecraft.ChatFormatting;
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

import java.util.ArrayList;
import java.util.List;

/**
 * Le hub Citizen (touche J ou /citizen), au style du design system « Citizen HUD » (composant MenuCitizen) :
 * un parchemin à rouleaux. Accueil = une tuile par mod (Économie, Hibou, Guildes, Craft, Factions,
 * Compétences…) ; un clic ouvre la page du mod avec ses actions ; « ← Retour » ou Échap revient à l'accueil.
 */
public class HubScreen extends Screen {
    // Textures du design system (9-slice), embarquées dans citizenhub
    private static final ResourceLocation PARCHEMIN = sprite("parchemin");
    private static final ResourceLocation ROULEAU = sprite("rouleau");
    private static final ResourceLocation BOUTON = sprite("bouton");
    private static final ResourceLocation BOUTON_SURVOL = sprite("bouton_survol");
    private static final ResourceLocation CASE = sprite("case_parchemin");

    // Couleurs du design system
    private static final int ENCRE_900 = 0xFF2B1D12, ENCRE_600 = 0xFF5C4530;
    private static final int PARCHEMIN_200 = 0xFFE3D0A2, PARCHEMIN_400 = 0xFFC4A46C;
    private static final int OR_700 = 0xFF8A6A24, OR_300 = 0xFFECD38E;
    private static final int ROUGE_800 = 0xFF5E1414;
    private static final int TEXTE_CLAIR = 0xFFF3EAD3;

    private static final int COLS = 4, TUILE_H = 42, ECART = 6;

    private final OpenHubPayload data;
    private final List<ItemStack> icons = new ArrayList<>();
    /** -1 = accueil (tuiles), sinon index de la section ouverte. */
    private int page = -1;
    private double scroll = 0;
    private int contentHeight = 0;

    // Géométrie calculée dans init()
    private int px, py, pw, ph;
    private int innerX, innerY, innerR, innerB, bodyTop, bodyBottom;

    private record Zone(int x, int y, int w, int h, int section, OpenHubPayload.Entry entry) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private final List<Zone> zones = new ArrayList<>();
    private Zone retour;

    public HubScreen(OpenHubPayload received) {
        super(Component.literal(received.titre()));
        this.data = withClientCommands(received);
        for (OpenHubPayload.Section s : data.sections()) {
            ResourceLocation id = ResourceLocation.tryParse(s.icone());
            ItemStack stack = id == null ? ItemStack.EMPTY : new ItemStack(BuiltInRegistries.ITEM.get(id));
            icons.add(stack.isEmpty() ? new ItemStack(Items.PAPER) : stack);
        }
    }

    private static ResourceLocation sprite(String nom) {
        return ResourceLocation.fromNamespaceAndPath(CitizenHub.MODID, "hud/" + nom);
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
        pw = Math.min(width - 16, 340);
        ph = Math.min(height - 16, 250);
        px = (width - pw) / 2;
        py = (height - ph) / 2;
        innerX = px + 12;
        innerR = px + pw - 12;
        innerY = py + 10;
        innerB = py + ph - 10;
        bodyTop = innerY + 20;
        bodyBottom = innerB - 14;
        scroll = 0;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ------------------------------------------------------------------ rendu

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick); // fond flouté vanilla
        RenderSystem.enableBlend();
        g.blitSprite(PARCHEMIN, px, py, pw, ph);
        g.blitSprite(ROULEAU, px - 3, py - 3, pw + 6, 6);
        g.blitSprite(ROULEAU, px - 3, py + ph - 3, pw + 6, 6);

        zones.clear();
        retour = null;
        if (page < 0 || page >= data.sections().size()) {
            page = -1;
            drawAccueil(g, mouseX, mouseY);
        } else {
            drawSection(g, mouseX, mouseY, data.sections().get(page));
        }
    }

    /** En-tête : « Citizen » à gauche, nom de la page à droite, filet en dessous. */
    private void entete(GuiGraphics g, String gauche, String droite) {
        g.drawString(font, Component.literal(gauche).withStyle(ChatFormatting.BOLD), innerX, innerY + 2, ENCRE_900, false);
        if (!droite.isEmpty()) {
            String d = fit(droite, innerR - innerX - font.width(gauche) - 30, false);
            g.drawString(font, d, innerR - font.width(d), innerY + 2, ENCRE_600, false);
        }
        g.fill(innerX, innerY + 14, innerR, innerY + 15, PARCHEMIN_400);
    }

    private void pied(GuiGraphics g, String texte) {
        g.fill(innerX, bodyBottom + 2, innerR, bodyBottom + 3, PARCHEMIN_400);
        String t = fit(texte, innerR - innerX, false);
        g.drawString(font, Component.literal(t).withStyle(ChatFormatting.ITALIC),
                px + pw / 2 - font.width(t) / 2, bodyBottom + 6, ENCRE_600, false);
    }

    private void drawAccueil(GuiGraphics g, int mouseX, int mouseY) {
        entete(g, "Citizen", data.titre());
        if (data.sections().isEmpty()) {
            int ny = py + ph / 2 - 5;
            for (FormattedCharSequence line : font.split(
                    Component.literal("Aucun module Citizen n'est disponible pour toi."), innerR - innerX)) {
                g.drawString(font, line, px + pw / 2 - font.width(line) / 2, ny, ENCRE_600, false);
                ny += 10;
            }
            pied(g, "Échap pour refermer le parchemin");
            return;
        }

        int tw = (innerR - innerX - (COLS - 1) * ECART) / COLS;
        int n = data.sections().size();
        int rows = (n + COLS - 1) / COLS;
        contentHeight = rows * (TUILE_H + ECART);
        clampScroll();

        g.enableScissor(innerX, bodyTop, innerR, bodyBottom);
        for (int i = 0; i < n; i++) {
            OpenHubPayload.Section s = data.sections().get(i);
            int tx = innerX + (i % COLS) * (tw + ECART);
            int ty = bodyTop + 4 + (i / COLS) * (TUILE_H + ECART) - (int) scroll;
            boolean hover = mouseX >= tx && mouseX < tx + tw && mouseY >= Math.max(ty, bodyTop)
                    && mouseY < Math.min(ty + TUILE_H, bodyBottom);

            if (hover) {
                g.fill(tx, ty, tx + tw, ty + TUILE_H, PARCHEMIN_200);
                contour(g, tx, ty, tw, TUILE_H, OR_700);
            }
            int cx = tx + tw / 2;
            g.blitSprite(CASE, cx - 9, ty + 3, 18, 18);
            g.renderItem(icons.get(i), cx - 8, ty + 4);

            List<FormattedCharSequence> nom = font.split(Component.literal(s.nom()), tw - 4);
            int ly = ty + 24;
            for (int k = 0; k < Math.min(2, nom.size()); k++) {
                FormattedCharSequence l = nom.get(k);
                g.drawString(font, l, cx - font.width(l) / 2, ly, ENCRE_900, false);
                ly += 9;
            }
            if (s.admin()) g.drawString(font, "✦", tx + tw - 8, ty + 2, ROUGE_800, false);
            if (ty + TUILE_H > bodyTop && ty < bodyBottom) zones.add(new Zone(tx, Math.max(ty, bodyTop), tw,
                    Math.min(ty + TUILE_H, bodyBottom) - Math.max(ty, bodyTop), i, null));
        }
        g.disableScissor();
        barre(g);
        pied(g, "Clique sur un module • ✦ = staff • Échap pour refermer");
    }

    private void drawSection(GuiGraphics g, int mouseX, int mouseY, OpenHubPayload.Section s) {
        // En-tête : bouton « ← Retour », icône et nom du module
        int bw = font.width("← Retour") + 14;
        boolean survolRetour = mouseX >= innerX && mouseX < innerX + bw && mouseY >= innerY - 1 && mouseY < innerY + 13;
        g.blitSprite(survolRetour ? BOUTON_SURVOL : BOUTON, innerX, innerY - 1, bw, 14);
        g.drawString(font, "← Retour", innerX + 7, innerY + 2, survolRetour ? OR_300 : TEXTE_CLAIR, true);
        retour = new Zone(innerX, innerY - 1, bw, 14, -1, null);

        g.renderItem(icons.get(page), innerX + bw + 6, innerY - 3);
        String titre = fit(s.nom() + (s.admin() ? "  [Staff]" : ""), innerR - innerX - bw - 30, true);
        g.drawString(font, Component.literal(titre).withStyle(ChatFormatting.BOLD), innerX + bw + 26, innerY + 2, ENCRE_900, false);
        g.fill(innerX, innerY + 14, innerR, innerY + 15, PARCHEMIN_400);

        int w = innerR - innerX - 6;
        g.enableScissor(innerX, bodyTop, innerR, bodyBottom);
        int y = bodyTop + 2 - (int) scroll;

        if (!s.description().isEmpty()) {
            for (FormattedCharSequence line : font.split(Component.literal(s.description()), w)) {
                g.drawString(font, line, innerX, y, ENCRE_600, false);
                y += 10;
            }
            y += 4;
        }
        if (s.entrees().isEmpty()) {
            for (FormattedCharSequence line : font.split(Component.literal(
                    "Ce module n'a pas de commande : il se découvre en jeu.").withStyle(ChatFormatting.ITALIC), w)) {
                g.drawString(font, line, innerX, y, ENCRE_600, false);
                y += 10;
            }
        }

        for (OpenHubPayload.Entry e : s.entrees()) {
            String tags = (e.admin() ? " [Admin]" : "") + (e.suggerer() ? " ✎" : "");
            List<FormattedCharSequence> nom = font.split(Component.literal(e.nom() + tags).withStyle(ChatFormatting.BOLD), w - 12);
            List<FormattedCharSequence> desc = e.description().isEmpty()
                    ? List.of() : font.split(Component.literal(e.description()), w - 12);
            int h = 6 + nom.size() * 10 + desc.size() * 10 + 4;
            boolean visible = y + h > bodyTop && y < bodyBottom;
            boolean hover = visible && mouseX >= innerX && mouseX < innerX + w && mouseY >= Math.max(y, bodyTop)
                    && mouseY < Math.min(y + h, bodyBottom);

            // Carte : fond parchemin foncé au survol, liseré or
            g.fill(innerX, y, innerX + w, y + h, hover ? PARCHEMIN_200 : 0x00000000);
            contour(g, innerX, y, w, h, hover ? OR_700 : PARCHEMIN_400);
            int ny = y + 5;
            for (FormattedCharSequence l : nom) {
                g.drawString(font, l, innerX + 6, ny, hover ? ROUGE_800 : ENCRE_900, false);
                ny += 10;
            }
            for (FormattedCharSequence l : desc) {
                g.drawString(font, l, innerX + 6, ny, ENCRE_600, false);
                ny += 10;
            }
            if (visible) zones.add(new Zone(innerX, Math.max(y, bodyTop), w,
                    Math.min(y + h, bodyBottom) - Math.max(y, bodyTop), page, e));
            y += h + 4;
        }
        g.disableScissor();
        contentHeight = (int) (y + scroll) - bodyTop;
        clampScroll();
        barre(g);
        pied(g, "Clique sur une action • ✎ = à compléter dans le chat • Échap = retour");
    }

    private void contour(GuiGraphics g, int x, int y, int w, int h, int c) {
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    private void clampScroll() {
        scroll = Mth.clamp(scroll, 0, Math.max(0, contentHeight - (bodyBottom - bodyTop)));
    }

    /** Barre de défilement en bois, à droite, quand le contenu dépasse. */
    private void barre(GuiGraphics g) {
        int visible = bodyBottom - bodyTop;
        int max = contentHeight - visible;
        if (max <= 0) return;
        int barH = Math.max(12, visible * visible / contentHeight);
        int barY = bodyTop + (int) ((visible - barH) * (scroll / max));
        g.fill(innerR + 3, bodyTop, innerR + 5, bodyBottom, PARCHEMIN_200);
        g.fill(innerR + 3, barY, innerR + 5, barY + barH, 0xFF6E4A2C);
    }

    /** Coupe un texte trop long avec « … » pour qu'il ne sorte jamais du parchemin. */
    private String fit(String text, int maxWidth, boolean bold) {
        Component c = bold ? Component.literal(text).withStyle(ChatFormatting.BOLD) : Component.literal(text);
        if (font.width(c) <= maxWidth) return text;
        String cut = text;
        while (!cut.isEmpty()) {
            cut = cut.substring(0, cut.length() - 1);
            Component t = bold ? Component.literal(cut + "…").withStyle(ChatFormatting.BOLD) : Component.literal(cut + "…");
            if (font.width(t) <= maxWidth) return cut + "…";
        }
        return "";
    }

    // ------------------------------------------------------------------ interactions

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (retour != null && retour.contains(mouseX, mouseY)) {
                ouvrir(-1);
                return true;
            }
            for (Zone z : zones) {
                if (!z.contains(mouseX, mouseY)) continue;
                if (z.entry() == null) ouvrir(z.section());
                else use(z.entry());
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void ouvrir(int section) {
        page = section;
        scroll = 0;
        playPage();
    }

    private void use(OpenHubPayload.Entry e) {
        playPage();
        if (e.suggerer()) {
            // Le joueur complète les arguments lui-même dans le chat.
            String cmd = e.commande();
            if (!cmd.endsWith(" ")) cmd = cmd + " ";
            minecraft.setScreen(new ChatScreen("/" + cmd));
        } else if (e.client()) {
            // Commande du mod installé sur ce PC (ex. /interface)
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
        scroll -= scrollY * 14;
        clampScroll();
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // Échap ou Retour arrière sur une page de module : on revient à l'accueil au lieu de fermer
        if (page >= 0 && (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_BACKSPACE)) {
            ouvrir(-1);
            return true;
        }
        if (minecraft != null && (minecraft.options.keyInventory.matches(keyCode, scanCode)
                || CitizenMenuKey.OPEN_MENU.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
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
