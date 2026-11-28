package fr.citizen.hub.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import fr.citizen.hub.CitizenHub;
import fr.citizen.hub.network.DanceStatePayload;
import fr.citizen.hub.network.StopDancePayload;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Côté joueur : qui danse quoi, passage en vue troisième personne pendant sa propre danse,
 * et arrêt dès que le joueur avance (ou bouge / saute).
 */
@EventBusSubscriber(modid = CitizenHub.MODID, value = Dist.CLIENT)
public final class DanceClient {
    private DanceClient() {}

    /** ID d'entité → danse en cours. */
    private static final Map<Integer, String> DANCING = new ConcurrentHashMap<>();
    /** Joueurs dont on a décalé le rendu (pour remettre la pile de transformation exactement comme avant). */
    private static final Set<Integer> PUSHED = new HashSet<>();

    private static CameraType cameraBefore = null;
    private static int stopCooldown = 0;

    public static String danceOf(int entityId) {
        return DANCING.get(entityId);
    }

    public static void state(DanceStatePayload p) {
        Minecraft mc = Minecraft.getInstance();
        boolean self = mc.player != null && mc.player.getId() == p.entityId();
        if (p.dance().isEmpty()) {
            DANCING.remove(p.entityId());
            if (self) restoreCamera(mc);
        } else {
            DANCING.put(p.entityId(), p.dance());
            if (self) {
                stopCooldown = 0;
                // On se voit danser : vue de dos le temps de la danse.
                if (cameraBefore == null) cameraBefore = mc.options.getCameraType();
                if (mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
        }
    }

    private static void restoreCamera(Minecraft mc) {
        if (cameraBefore != null) {
            if (mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK) mc.options.setCameraType(cameraBefore);
            cameraBefore = null;
        }
    }

    /** Le joueur avance (ou bouge, saute, s'accroupit) : il arrête de danser. */
    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;
        if (stopCooldown > 0) stopCooldown--;
        if (!DANCING.containsKey(player.getId()) || stopCooldown > 0) return;
        var in = player.input;
        boolean moving = in.forwardImpulse != 0 || in.leftImpulse != 0 || in.jumping || in.shiftKeyDown;
        if (moving && mc.getConnection() != null) {
            PacketDistributor.sendToServer(StopDancePayload.INSTANCE);
            stopCooldown = 10; // évite d'envoyer le paquet à chaque tick en attendant la réponse
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        DANCING.clear();
        PUSHED.clear();
        restoreCamera(Minecraft.getInstance());
    }

    // ------------------------------------------------------------------ rendu : sautillement et rotation du corps entier

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void beforeRender(RenderPlayerEvent.Pre event) {
        if (event.isCanceled()) return;
        Player player = event.getEntity();
        String dance = DANCING.get(player.getId());
        if (dance == null) return;
        float t = player.tickCount + event.getPartialTick();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        PUSHED.add(player.getId());
        pose.translate(0.0, DanceAnimations.bob(dance, t), 0.0);
        float spin = DanceAnimations.spin(dance, t);
        if (spin != 0f) pose.mulPose(Axis.YP.rotationDegrees(spin));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void afterRender(RenderPlayerEvent.Post event) {
        if (PUSHED.remove(event.getEntity().getId())) event.getPoseStack().popPose();
    }
}
