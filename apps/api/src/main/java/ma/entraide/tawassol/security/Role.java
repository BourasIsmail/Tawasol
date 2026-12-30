package ma.entraide.tawassol.security;

/** Deux rôles seulement : l'agent (ses propres données) et l'administrateur (gestion des comptes, de la paie, des notes et des documents). */
public enum Role {
    AGENT, ADMIN;

    /** Les anciens profils (rh, responsable) n'existent plus : toute valeur autre qu'« admin » est un agent. */
    public static Role fromDb(String value) { return "admin".equalsIgnoreCase(value) ? ADMIN : AGENT; }
    public String db() { return name().toLowerCase(); }
}
