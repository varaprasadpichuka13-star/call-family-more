package com.ammaclose.app.data

data class MosamResult(val warningTelugu: String, val explanation: String, val simulated: Boolean = true)

interface MosamService { suspend fun check(message: String): MosamResult }

/** Development-only result. It never certifies a message as safe. */
class MockMosamService : MosamService {
    override suspend fun check(message: String): MosamResult = MosamResult(
        warningTelugu = "జాగ్రత్త. ఇది మోసం కావచ్చు.",
        explanation = "ఇది నమూనా విశ్లేషణ మాత్రమే. డబ్బు పంపవద్దు, లింక్ తెరవవద్దు. మీ కుటుంబ సభ్యుడితో నిర్ధారించుకోండి. డబ్బు పోయి ఉంటే 1930కి కాల్ చేయండి."
    )
}

