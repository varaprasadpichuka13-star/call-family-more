package com.ammaclose.app.data

import java.time.LocalDate

internal data class StarterRequest(val day: LocalDate, val language: String, val preferredTopics: List<String> = emptyList())
internal data class Starter(val text: String, val languageTag: String)
internal sealed interface StarterSpeech {
    data class Offline(val starter: Starter) : StarterSpeech
    data class Wav(val bytes: ByteArray) : StarterSpeech
}

// Future gateway adapters can generate with 105B and return localized Bulbul WAV audio.
internal interface ConversationService {
    suspend fun generate(request: StarterRequest, index: Int): Starter
    suspend fun synthesize(starter: Starter): StarterSpeech
}

internal object BundledConversations : ConversationService {
    private val prompts = listOf(
        "What game did you love playing after school? How did you play it?" to "చిన్నప్పుడు బడి నుంచి వచ్చాక ఏ ఆట ఇష్టంగా ఆడేవారు? ఎలా ఆడేవారు?",
        "What was the nicest part of your day today?" to "ఈ రోజు మీకు బాగా నచ్చిన విషయం ఏంటి?",
        "Which dish reminds you of home? Who taught you to make it?" to "ఏ వంటకం తింటే మీకు ఇల్లు గుర్తొస్తుంది? అది చేయడం ఎవరు నేర్పారు?",
        "What little habit has helped you feel better lately?" to "ఈ మధ్య ఏ చిన్న అలవాటు వల్ల మీకు కాస్త హాయిగా అనిపిస్తోంది?",
        "Which family celebration still makes you smile?" to "మన ఇంట్లో జరిగిన ఏ వేడుక గుర్తొస్తే ఇప్పటికీ మీకు నవ్వొస్తుంది?",
        "What advice would you give your younger self?" to "చిన్నప్పటి మీతో ఇప్పుడు మాట్లాడగలిగితే ఏ సలహా ఇస్తారు?",
        "Who was your closest childhood friend? What did you do together?" to "చిన్నప్పుడు మీకు బాగా దగ్గరైన స్నేహితులు ఎవరు? కలిసి ఏం చేసేవారు?",
        "If we had a whole day together, how would you like to spend it?" to "మనిద్దరం ఒక రోజంతా కలిసి ఉంటే ఏం చేయాలనుకుంటున్నారు?",
        "What’s your secret for making your favorite dish taste so good?" to "మీకు ఇష్టమైన వంట అంత రుచిగా రావడానికి మీ చిట్కా ఏంటి?",
        "What helps you relax after a busy day?" to "రోజంతా పనులతో అలసిపోయాక మీకు ఎలా విశ్రాంతి తీసుకోవడం ఇష్టం?",
        "Which family tradition would you like us to keep going?" to "మన కుటుంబంలో ఏ సంప్రదాయాన్ని మనం కొనసాగించాలని మీరు కోరుకుంటున్నారు?",
        "What’s one thing you learned from your parents that you still do?" to "మీ అమ్మానాన్నల దగ్గర నేర్చుకుని ఇప్పటికీ చేస్తున్న పని ఏంటి?"
    )

    fun pick(day: LocalDate, saved: String?, another: Boolean = false): Int {
        val previous = saved?.substringAfter(':', "")?.toIntOrNull()?.takeIf { it in prompts.indices }
        val today = if (previous != null && saved.substringBefore(':') == day.toString()) previous
            else if (previous != null) (previous + 1) % prompts.size
            else Math.floorMod(day.toEpochDay(), prompts.size.toLong()).toInt()
        return if (another) (today + 1) % prompts.size else today
    }

    override suspend fun generate(request: StarterRequest, index: Int) = localPrompt(request, index)

    fun localPrompt(request: StarterRequest, index: Int): Starter {
        val (en, te) = prompts[index]
        return if (request.language == "te") Starter(te, "te-IN") else Starter(en, "en-IN")
    }

    override suspend fun synthesize(starter: Starter) = StarterSpeech.Offline(starter)
}
