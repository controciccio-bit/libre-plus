package com.example.data

import java.util.Locale

data class AdvicePreferencesState(
    val favoriteCardIds: Set<String> = emptySet(),
    val contextualAlertsEnabled: Boolean = true,
    val mutedCategories: Set<PatternCategory> = emptySet(),
    val notifiedSignatures: Set<String> = emptySet()
)

data class ContextualAdviceItem(
    val signature: String,
    val pattern: DetectedPattern,
    val categoryLabel: String,
    val headline: String,
    val prudentMessage: String,
    val supportingItems: List<String>,
    val alreadyNotified: Boolean
)

data class EducationalCard(
    val id: String,
    val topicTag: String,
    val title: String,
    val summary: String,
    val keyPoints: List<String>,
    val whenToContactDoctor: String
)

object AdviceSafetyValidator {
    private val PROHIBITED_PATTERNS = listOf(
        Regex("\\b(aumenta|riduci|diminuisci|abbassa|alza|cambia|modifica|correggi)\\s+(la|il|lo|i|gli|le|l'|tua|tuo)?\\s*(dose|dosi|boli|bolo|unità|rapporto|i:c|isf|basale|target|glicemia target)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(imposta|usa|fai|inietta|somministra|prendi)\\s+\\d+([.,]\\d+)?\\s*(u|unità|unita)\\b", RegexOption.IGNORE_CASE),
        Regex("\\bsostituisci\\s+(la\\s+)?terapia\\b", RegexOption.IGNORE_CASE)
    )

    fun isSafe(text: String): Boolean {
        if (text.isBlank()) return true
        return PROHIBITED_PATTERNS.none { it.containsMatchIn(text) }
    }

    fun sanitizeOrFallback(text: String, fallback: String): String =
        if (isSafe(text)) text else fallback
}

object AdviceEngine {

    const val MEDICAL_DISCLAIMER_IT =
        "Avviso educativo: queste osservazioni e schede informative descrivono andamenti e concetti generali per uso personale e non sostituiscono il parere del diabetologo né propongono modifiche a dosi, rapporti I:C, ISF, basale o target."

    const val WHEN_TO_CONTACT_DOCTOR_GENERAL =
        "Contatta tempestivamente il diabetologo o il team curante in caso di ipoglicemie frequenti o severe (< 54 mg/dL), episodi di ipoglicemia notturna ripetuta, iperglicemia persistente (> 250–300 mg/dL) con chetoni positivi, nausea/vomito o dubbi sulla gestione durante malattia acuta."

    val educationalCards: List<EducationalCard> = listOf(
        EducationalCard(
            id = "extended_bolus_fat_meals",
            topicTag = "Bolo e pasti complessi",
            title = "Bolo prolungato e pasti ricchi di grassi",
            summary = "Come grassi e proteine influenzano i tempi di assorbimento di pizza, fritti e piatti elaborati.",
            keyPoints = listOf(
                "Grassi e proteine rallentano lo svuotamento gastrico: il picco glicemico può spostarsi tra 2 e 5 ore dopo il pasto.",
                "Un bolo diviso (parte immediata + parte prolungata in 1–3 ore) aiuta a non coprire tutto subito quando l'assorbimento è lento.",
                "Annotare l'esito a 2 ore e l'andamento del sensore fino a 4–5 ore aiuta a confrontare come reagisci ai diversi piatti.",
                "In modalità penna, ricorda che la seconda parte è effettiva solo se somministrata e confermata."
            ),
            whenToContactDoctor = "Chiedi indicazioni al diabetologo se riscontri sistematicamente ipoglicemie nelle prime 2 ore seguite da rialzi tardivi dopo pasti ricchi di grassi."
        ),
        EducationalCard(
            id = "hypo_management",
            topicTag = "Sicurezza",
            title = "Gestione dell'ipoglicemia (regola del 15)",
            summary = "Passi pratici in caso di glicemia bassa (< 70 mg/dL o sintomi compatibili).",
            keyPoints = listOf(
                "Assumi carboidrati semplici a rapido assorbimento (es. ~15 g di zucchero, succo o compresse di glucosio; evita cibi molto grassi come il cioccolato perché rallentano il recupero).",
                "Attendi circa 15 minuti a riposo e ricontrolla la glicemia capillare o tramite lettura affidabile (il sensore interstiziale può avere un lieve ritardo durante variazioni rapide).",
                "Se la glicemia resta sotto soglia dopo 15 minuti, ripeti una porzione di zuccheri rapidi seguendo il piano ricevuto dal medico.",
                "Registra l'episodio e il ricontrollo nel diario per poter ricostruire cause ricorrenti (sport, IOB, pasto stimato)."
            ),
            whenToContactDoctor = "Contatta subito il medico se si verificano episodi < 54 mg/dL, perdita di sensibilità ai sintomi ipoglicemici o necessità di assistenza esterna."
        ),
        EducationalCard(
            id = "sport_activity",
            topicTag = "Attività fisica",
            title = "Sport, movimento e variabilità glicemica",
            summary = "Differenze tra attività aerobica, sforzi intensi brevi ed effetto ritardato nelle ore successive.",
            keyPoints = listOf(
                "L'attività aerobica continuativa (corsa, bici, nuoto, camminata veloce) tende ad aumentare la sensibilità all'insulina durante e anche per diverse ore dopo la fine.",
                "Attività intense e anaerobiche (sprint, pesi massimali, gare) possono causare un rialzo temporaneo legato agli ormoni da stress, seguito da un calo tardivo.",
                "Segna il tag \"Sport\" nel diario per correlare le letture delle 3–6 ore successive e della notte.",
                "Avere sempre con sé zuccheri rapidi e verificare l'andamento prima, durante e dopo la sessione migliora la sicurezza."
            ),
            whenToContactDoctor = "Concorda con il diabetologo un protocollo personalizzato per allenamenti prolungati, gare o se noti ipoglicemie ricorrenti nella notte post-sport."
        ),
        EducationalCard(
            id = "alcohol_night",
            topicTag = "Sera e notte",
            title = "Alcol e rischio di ipoglicemia notturna",
            summary = "Perché il consumo di alcol può mascherare o favorire cali glicemici tardivi durante il sonno.",
            keyPoints = listOf(
                "Il fegato dà priorità al metabolismo dell'alcol, riducendo temporaneamente il rilascio di glucosio di riserva anche per 8–12 ore.",
                "Alcune bevande (birra, cocktail dolci) contengono carboidrati che possono alzare la glicemia inizialmente e poi esporre a cali ritardati.",
                "Non assumere alcol a stomaco vuoto e associa uno spuntino con carboidrati secondo le indicazioni ricevute dal curante.",
                "Usa il tag \"Alcol\" nel diario per identificare eventuali discese notturne correlate."
            ),
            whenToContactDoctor = "Parla con il medico se hai difficoltà a riconoscere i sintomi di ipoglicemia la sera o dopo eventi sociali, o in caso di cali notturni severi."
        ),
        EducationalCard(
            id = "illness_ketones",
            topicTag = "Giorni di malattia",
            title = "Malattia, febbre e controllo dei chetoni",
            summary = "Cosa monitorare durante infezioni, febbre, vomito o iperglicemia persistente.",
            keyPoints = listOf(
                "Infezioni, febbre o stress fisico aumentano gli ormoni controregolatori e possono far salire la glicemia anche mangiando poco.",
                "Idratarsi regolarmente con acqua o soluzioni non zuccherate è fondamentale per prevenire disidratazione.",
                "Controlla i chetoni ematici o urinari se la glicemia rimane sopra ~250 mg/dL, in presenza di nausea, vomito, dolore addominale o malessere.",
                "Annota in modo strutturato malattia, temperatura/sintomi e valore dei chetoni nel diario."
            ),
            whenToContactDoctor = "Contatta subito il medico o il pronto soccorso se i chetoni sono moderati/alti, in caso di vomito persistente, incapacità di idratarsi o respiro affannoso."
        ),
        EducationalCard(
            id = "carb_counting_labels",
            topicTag = "Alimentazione",
            title = "Conteggio carboidrati ed etichette nutrizionali",
            summary = "Consigli pratici su peso a crudo vs cotto, etichette per 100 g e porzioni reali.",
            keyPoints = listOf(
                "Verifica sempre se i carboidrati in etichetta si riferiscono a 100 g di prodotto oppure alla porzione consigliata dal produttore.",
                "Pasta, riso e legumi cambiano peso con la cottura: conoscere la resa (es. peso a crudo vs piatto finito) riduce gli errori di stima.",
                "Ricorda che anche snack piccoli, condimenti pronti, salse e bevande possono contenere zuccheri rilevanti.",
                "Quando usi un piatto noto nei Preferiti o ripeti un pasto dal diario, controlla sempre la quantità reale nel piatto."
            ),
            whenToContactDoctor = "Valuta con il team dietistico o diabetologico eventuali dubbi su alimenti complessi o piatti fuori casa ricorrenti."
        ),
        EducationalCard(
            id = "travel_storage",
            topicTag = "Viaggi e logistica",
            title = "Viaggi, fusi orari e conservazione insulina",
            summary = "Preparazione scorte, temperature di conservazione e continuità di monitoraggio.",
            keyPoints = listOf(
                "Trasporta insulina, sensori, aghi/set e strumenti di controllo sempre nel bagaglio a mano, mai nella stiva dell'aereo dove può congelare.",
                "Proteggi le penne dal caldo estremo (> 30°C) e dal gelo diretto usando custodie termiche dedicate.",
                "Porta scorte extra (almeno il doppio del fabbisogno stimato per i giorni di viaggio) e una copia della prescrizione medica.",
                "Nei cambi di fuso orario, mantieni riferimenti chiari sugli orari dei pasti e confrontati prima della partenza con il curante."
            ),
            whenToContactDoctor = "Prima di viaggi lunghi con cambi di fuso orario significativi o in climi estremi, concorda in anticipo il piano logistico con il diabetologo."
        )
    )

    fun buildContextualAdvice(
        patterns: List<DetectedPattern>,
        preferences: AdvicePreferencesState
    ): List<ContextualAdviceItem> {
        return patterns
            .filter { it.category !in preferences.mutedCategories }
            .map { p ->
                val sig = patternSignature(p)
                val safeHeadline = AdviceSafetyValidator.sanitizeOrFallback(
                    p.title,
                    "Osservazione ricorrente dai dati (${p.category.labelIt})"
                )
                val safeMessage = AdviceSafetyValidator.sanitizeOrFallback(
                    p.observationText,
                    "Osservazione su ${p.eventCount} eventi negli ultimi ${p.periodDays} giorni. Confrontati con il diabetologo."
                )
                ContextualAdviceItem(
                    signature = sig,
                    pattern = p,
                    categoryLabel = p.category.labelIt,
                    headline = safeHeadline,
                    prudentMessage = safeMessage,
                    supportingItems = p.supportingItems,
                    alreadyNotified = sig in preferences.notifiedSignatures
                )
            }
    }

    fun selectNextUnnotifiedTip(
        patterns: List<DetectedPattern>,
        preferences: AdvicePreferencesState
    ): ContextualAdviceItem? {
        if (!preferences.contextualAlertsEnabled) return null
        return buildContextualAdvice(patterns, preferences)
            .firstOrNull { !it.alreadyNotified }
    }

    fun patternSignature(pattern: DetectedPattern): String {
        val window = pattern.timeWindowLabel?.lowercase(Locale.ROOT)?.replace(" ", "") ?: "all"
        return "${pattern.category.name}_${window}_${pattern.periodDays}d"
    }

    fun searchCards(query: String, favoriteIds: Set<String>, onlyFavorites: Boolean): List<EducationalCard> {
        val q = query.trim().lowercase(Locale.ROOT)
        return educationalCards.filter { card ->
            val favMatch = !onlyFavorites || card.id in favoriteIds
            val queryMatch = q.isBlank() ||
                card.title.lowercase(Locale.ROOT).contains(q) ||
                card.summary.lowercase(Locale.ROOT).contains(q) ||
                card.topicTag.lowercase(Locale.ROOT).contains(q) ||
                card.keyPoints.any { it.lowercase(Locale.ROOT).contains(q) }
            favMatch && queryMatch
        }
    }
}

object VisitQuestionGenerator {

    fun generate(
        patterns: List<DetectedPattern>,
        stats14: PeriodSensorStatistics?,
        stats90: PeriodSensorStatistics?,
        parameterHistory: List<ParameterChangeEntry>
    ): List<String> {
        val questions = LinkedHashSet<String>()

        patterns.forEach { p ->
            val q = when (p.category) {
                PatternCategory.NOCTURNAL_DROP -> {
                    val slot = p.timeWindowLabel ?: "ore notturne"
                    "Ho osservato ${p.eventCount} discese notturne nella fascia $slot negli ultimi ${p.periodDays} giorni: quali strategie preventive o approfondimenti possiamo valutare?"
                }
                PatternCategory.REPEATED_POST_MEAL_HIGH ->
                    "Dopo \"${p.title.removePrefix("Post-pasto alto ripetuto: ")}\" ho avuto ${p.eventCount} valori post-pasto ≥ 180 mg/dL negli ultimi ${p.periodDays} giorni: come posso gestire meglio questo tipo di pasto (es. tempi o bolo diviso)?"
                PatternCategory.HYPO_AFTER_HIGH_IOB_CORRECTION ->
                    "In ${p.eventCount} episodi recenti ho registrato una ipoglicemia entro 3 ore da una correzione fatta con insulina attiva elevata: come gestire in sicurezza le correzioni ravvicinate?"
                PatternCategory.SPORT_ALCOHOL_EFFECT ->
                    "Ho notato un andamento particolare associato a \"${p.title}\" (${p.eventCount} eventi): quali precauzioni pratiche consiglia prima, durante e nelle ore successive?"
            }
            if (AdviceSafetyValidator.isSafe(q)) {
                questions.add(q)
            }
        }

        if (stats14 != null && stats14.isSufficient) {
            if (stats14.below70Percent >= 4) {
                questions.add("Negli ultimi 14 giorni il tempo sotto 70 mg/dL è stato ${stats14.below70Percent}% (sotto 54: ${stats14.below54Percent}%): in quali fasce orarie conviene concentrare l'attenzione durante la visita?")
            }
            if ((stats14.cvPercent ?: 0.0) >= 36.0) {
                val cvStr = String.format(Locale.ITALY, "%.1f%%", stats14.cvPercent)
                questions.add("La variabilità glicemica (CV) degli ultimi 14 giorni è risultata $cvStr: quali abitudini alimentari o di timing possono aiutare a renderla più stabile?")
            }
        } else if (stats90 != null && stats90.isSufficient && stats90.above180Percent >= 35) {
            questions.add("Su 90 giorni il tempo sopra 180 mg/dL è stato ${stats90.above180Percent}% (GMI stimata ${SensorStatisticsEngine.formatPercent1Dec(stats90.estimatedGmiPercent)}): su quali momenti della giornata lavoriamo insieme?")
        }

        if (parameterHistory.isNotEmpty()) {
            val recent = parameterHistory.take(3).joinToString(", ") { it.parameterName }
            questions.add("Di recente ho aggiornato nello storico i parametri ($recent): i risultati attuali nel diario e nel sensore sono coerenti con gli obiettivi della visita?")
        }

        if (questions.isEmpty()) {
            questions.add("Guardando il diario recente e l'andamento complessivo, ci sono fasce orarie o situazioni specifiche su cui concentrarci al prossimo controllo?")
            questions.add("In caso di pasti ricchi di grassi, sport o malattia acuta, il mio piano attuale di gestione e monitoraggio dei chetoni è ancora adeguato?")
        }

        return questions.toList()
    }
}
