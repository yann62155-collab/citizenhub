package fr.citizen.hub.client;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;

/**
 * Animations des danses, calculées à chaque image à partir du temps (en ticks).
 * Appelé à la fin de PlayerModel#setupAnim (voir mixin/PlayerModelMixin) : on remplace la pose
 * des bras, des jambes et de la tête. Les angles sont en radians.
 *
 * Repères du modèle : xRot négatif = membre levé vers l'avant ; bras droit vers l'extérieur = zRot positif,
 * bras gauche vers l'extérieur = zRot négatif.
 */
public final class DanceAnimations {
    private DanceAnimations() {}

    private static final float PI = (float) Math.PI;

    public static void apply(PlayerModel<?> m, LivingEntity entity, float t) {
        String dance = DanceClient.danceOf(entity.getId());
        if (dance == null) return;

        neutral(m);
        switch (dance) {
            case "gigue" -> gigue(m, t);
            case "ronde" -> ronde(m, t);
            case "reverence" -> reverence(m, t);
            case "dragon" -> dragon(m, t);
            case "victoire" -> victoire(m, t);
            case "barde" -> barde(m, t);
            case "applaudir" -> applaudir(m, t);
            default -> { return; }
        }
        // Les couches du skin (manches, pantalon, veste, chapeau) suivent les membres.
        m.hat.copyFrom(m.head);
        m.jacket.copyFrom(m.body);
        m.leftSleeve.copyFrom(m.leftArm);
        m.rightSleeve.copyFrom(m.rightArm);
        m.leftPants.copyFrom(m.leftLeg);
        m.rightPants.copyFrom(m.rightLeg);
    }

    /** Sautillement du corps entier (en blocs), appliqué au rendu. */
    public static double bob(String dance, float t) {
        return switch (dance) {
            case "gigue" -> Math.abs(Mth.sin(t * 0.45f)) * 0.07;
            case "ronde" -> Math.abs(Mth.sin(t * 0.3f)) * 0.06;
            case "dragon" -> (Mth.sin(t * 0.35f) + 1f) * 0.05;
            case "victoire" -> Math.abs(Mth.sin(t * 0.25f)) * 0.32;
            case "barde" -> Math.abs(Mth.sin(t * 0.2f)) * 0.04;
            case "applaudir" -> Math.abs(Mth.sin(t * 0.6f)) * 0.02;
            default -> 0.0;
        };
    }

    /** Rotation du corps entier autour de lui-même (en degrés), appliquée au rendu. */
    public static float spin(String dance, float t) {
        return switch (dance) {
            case "ronde" -> (t * 6f) % 360f;
            case "barde" -> Mth.sin(t * 0.1f) * 18f;
            case "gigue" -> Mth.sin(t * 0.08f) * 12f;
            default -> 0f;
        };
    }

    // ------------------------------------------------------------------ danses

    private static void gigue(PlayerModel<?> m, float t) {
        float s = Mth.sin(t * 0.45f);
        // Les pieds frappent le plancher à tour de rôle
        m.rightLeg.xRot = -0.9f * Math.max(0f, s);
        m.leftLeg.xRot = -0.9f * Math.max(0f, -s);
        // Poings sur les hanches
        m.rightArm.zRot = 0.75f;
        m.rightArm.xRot = -0.25f;
        m.leftArm.zRot = -0.75f;
        m.leftArm.xRot = -0.25f;
        m.head.zRot = 0.12f * s;
    }

    private static void ronde(PlayerModel<?> m, float t) {
        float w = Mth.sin(t * 0.3f);
        m.rightArm.xRot = -2.7f;
        m.rightArm.zRot = 0.35f + 0.2f * w;
        m.leftArm.xRot = -2.7f;
        m.leftArm.zRot = -0.35f - 0.2f * w;
        float step = Mth.sin(t * 0.6f) * 0.35f;
        m.rightLeg.xRot = step;
        m.leftLeg.xRot = -step;
        m.head.xRot = -0.2f;
    }

    private static void reverence(PlayerModel<?> m, float t) {
        float p = (t % 60f) / 60f;
        float b = Mth.sin(PI * Mth.clamp((p - 0.1f) / 0.65f, 0f, 1f)); // 0 → 1 → 0 : on s'incline puis on se relève
        // Buste incliné (même principe que l'accroupissement vanilla)
        m.body.xRot = 0.55f * b;
        m.body.y = 3.2f * b;
        m.head.y = 4.2f * b;
        m.head.xRot = 0.5f * b;
        m.rightArm.y = 2f + 3.2f * b;
        m.leftArm.y = 2f + 3.2f * b;
        m.rightLeg.z = 0.1f + 4f * b;
        m.leftLeg.z = 0.1f + 4f * b;
        m.rightLeg.y = 12f + 0.2f * b;
        m.leftLeg.y = 12f + 0.2f * b;
        // Le bras droit balaie devant, le gauche passe dans le dos, une jambe recule
        m.rightArm.xRot = -1.3f * b;
        m.rightArm.zRot = 0.25f * b;
        m.leftArm.xRot = 0.9f * b;
        m.leftArm.zRot = -0.15f;
        m.leftLeg.xRot = 0.45f * b;
    }

    private static void dragon(PlayerModel<?> m, float t) {
        float w = Mth.sin(t * 0.35f);
        // Les bras battent comme des ailes
        m.rightArm.zRot = 1.25f + 0.6f * w;
        m.rightArm.xRot = 0.25f;
        m.leftArm.zRot = -1.25f - 0.6f * w;
        m.leftArm.xRot = 0.25f;
        m.head.xRot = -0.3f + 0.1f * w;
        float step = Mth.sin(t * 0.175f) * 0.25f;
        m.rightLeg.xRot = step;
        m.leftLeg.xRot = -step;
    }

    private static void victoire(PlayerModel<?> m, float t) {
        float a = Mth.sin(t * 0.5f);
        m.rightArm.xRot = -2.6f - 0.45f * a;
        m.rightArm.zRot = 0.25f;
        m.leftArm.xRot = -2.6f + 0.45f * a;
        m.leftArm.zRot = -0.25f;
        float jump = Math.abs(Mth.sin(t * 0.25f));
        m.rightLeg.xRot = -0.2f * jump;
        m.leftLeg.xRot = -0.2f * jump;
        m.head.xRot = -0.35f;
    }

    private static void barde(PlayerModel<?> m, float t) {
        float c = t * 0.3f;
        // Moulinets de bras décalés
        m.rightArm.xRot = -1.1f + 0.9f * Mth.sin(c);
        m.rightArm.zRot = 0.45f + 0.3f * Mth.cos(c);
        m.leftArm.xRot = -1.1f + 0.9f * Mth.sin(c + PI);
        m.leftArm.zRot = -0.45f - 0.3f * Mth.cos(c + PI);
        float sway = Mth.sin(t * 0.2f);
        m.head.zRot = 0.18f * sway;
        m.rightLeg.zRot = 0.08f + 0.06f * sway;
        m.leftLeg.zRot = -0.08f + 0.06f * sway;
    }

    private static void applaudir(PlayerModel<?> m, float t) {
        float clap = Math.abs(Mth.sin(t * 0.6f));
        m.rightArm.xRot = -1.25f;
        m.leftArm.xRot = -1.25f;
        m.rightArm.yRot = -(0.2f + 0.4f * clap);
        m.leftArm.yRot = 0.2f + 0.4f * clap;
        m.rightArm.zRot = 0f;
        m.leftArm.zRot = 0f;
        m.head.xRot = -0.1f;
    }

    /** Pose de départ : on part toujours de la même posture debout, sans le balancement de la marche. */
    private static void neutral(PlayerModel<?> m) {
        reset(m.rightArm);
        reset(m.leftArm);
        reset(m.rightLeg);
        reset(m.leftLeg);
        m.body.xRot = 0f;
        m.body.yRot = 0f;
        m.body.zRot = 0f;
        m.head.zRot = 0f;
    }

    private static void reset(ModelPart p) {
        p.xRot = 0f;
        p.yRot = 0f;
        p.zRot = 0f;
    }
}
