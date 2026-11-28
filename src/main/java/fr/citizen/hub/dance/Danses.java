package fr.citizen.hub.dance;

import java.util.List;

/** Liste des danses (commune au serveur et au client). L'animation de chacune est dans client/DanceAnimations. */
public final class Danses {
    private Danses() {}

    public record Danse(String id, String nom) {}

    public static final List<Danse> ALL = List.of(
            new Danse("gigue", "Gigue de taverne"),
            new Danse("ronde", "Ronde du royaume"),
            new Danse("reverence", "Révérence de la cour"),
            new Danse("dragon", "Danse du dragon"),
            new Danse("victoire", "Danse de la victoire"),
            new Danse("barde", "Pas du barde"),
            new Danse("applaudir", "Applaudir"));

    public static Danse get(String id) {
        if (id == null) return null;
        for (Danse d : ALL) if (d.id().equalsIgnoreCase(id)) return d;
        return null;
    }
}
