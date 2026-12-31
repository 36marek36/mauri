package com.example.mauri.enums;

public enum NotificationType {
    // Zápasy – výsledky
    MATCH_RESULT_PENDING,   // Protihráč zadal výsledok, čaká sa na schválenie
    MATCH_RESULT_APPROVED,  // Výsledok bol schválený
    MATCH_RESULT_REJECTED,  // Výsledok bol zamietnutý

    // Zápasy – organizácia
    MATCH_INVITATION,       // Hráč dostal výzvu na zápas
    MATCH_REMINDER,         // Pripomienka blížiaceho sa zápasu
    MATCH_RESCHEDULED,      // Zmenil sa termín zápasu
    MATCH_CANCELLED,        // Zápas bol zrušený

    // Administrátor
    ADMIN_MESSAGE,          // Správa od administrátora
    USER_MESSAGE,           // Správa od užívatela

    // Systém
    SYSTEM_MESSAGE          // Automatická systémová informácia
}
