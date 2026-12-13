package com.example.mse.logic

enum class Regime(val title: String) {
    IDLE("Холостий хід / кавітаційна зона"),
    PARTIAL("Часткове навантаження"),
    OPTIMAL("Оптимальний режим"),
    OVERLOAD("Перевантаження")
}

data class RegimeInput(val upstreamM: Double, val downstreamM: Double, val flowM3s: Double, val efficiency: Double)

data class RegimeResult(val headM: Double, val powerMw: Double, val loadPercent: Double, val regime: Regime, val warnings: List<String>)

enum class RegimeField { UPSTREAM, DOWNSTREAM, FLOW, EFFICIENCY }

// Гідроагрегат ГА-3 Кременчуцької ГЕС (з паспорта в Task 23): Nном = 117 МВт, Qmax ≈ 800 м³/с.
object RegimeCalculator {
    const val RATED_MW = 117.0
    const val MAX_FLOW = 800.0
    private const val G = 9.81
    private const val RHO = 1000.0

    fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

    // Кожне поле перевіряється окремо, а співвідношення між полями (НБ < ВБ) — після цього,
    // щоб користувач бачив усі помилки одразу, а не по одній.
    fun validate(upstream: String, downstream: String, flow: String, efficiency: String): Pair<RegimeInput?, Map<RegimeField, String>> {
        val errors = mutableMapOf<RegimeField, String>()
        val up = parse(upstream)
        val down = parse(downstream)
        val q = parse(flow)
        val eta = parse(efficiency)
        when {
            up == null -> errors[RegimeField.UPSTREAM] = "Введіть число"
            up !in ReservoirModel.RMO..ReservoirModel.FPR -> errors[RegimeField.UPSTREAM] = "Допустимо ${ReservoirModel.RMO}…${ReservoirModel.FPR} м"
        }
        when {
            down == null -> errors[RegimeField.DOWNSTREAM] = "Введіть число"
            down < 0 -> errors[RegimeField.DOWNSTREAM] = "Не може бути від'ємним"
        }
        when {
            q == null -> errors[RegimeField.FLOW] = "Введіть число"
            q < 0 -> errors[RegimeField.FLOW] = "Не може бути від'ємною"
            q > MAX_FLOW -> errors[RegimeField.FLOW] = "Більше пропускної здатності ${MAX_FLOW.toInt()} м³/с"
        }
        when {
            eta == null -> errors[RegimeField.EFFICIENCY] = "Введіть число"
            eta !in 0.5..0.97 -> errors[RegimeField.EFFICIENCY] = "ККД 0,5…0,97"
        }
        if (up != null && down != null && errors[RegimeField.DOWNSTREAM] == null && down >= up) {
            errors[RegimeField.DOWNSTREAM] = "НБ має бути нижче ВБ"
        }
        return (if (errors.isEmpty()) RegimeInput(up!!, down!!, q!!, eta!!) else null) to errors
    }

    // N = ρ·g·Q·H·η, Вт → МВт.
    fun compute(input: RegimeInput): RegimeResult {
        val head = input.upstreamM - input.downstreamM
        val power = RHO * G * input.flowM3s * head * input.efficiency / 1e6
        val load = power / RATED_MW * 100
        val regime = when {
            load > 105 -> Regime.OVERLOAD
            load >= 70 -> Regime.OPTIMAL
            load >= 20 -> Regime.PARTIAL
            else -> Regime.IDLE
        }
        val warnings = buildList {
            if (input.upstreamM > ReservoirModel.NPR) add("Рівень ВБ вище НПР — збільшити скид")
            if (head < 12) add("Низький напір ${"%.1f".format(java.util.Locale.US, head)} м — ККД турбіни падає")
            if (regime == Regime.IDLE && input.flowM3s > 0) add("Тривала робота нижче 20 % Nном спричиняє кавітацію")
            if (regime == Regime.OVERLOAD) add("Перевищено 105 % Nном — зменшити відкриття напрямного апарата")
        }
        return RegimeResult(head, power, load, regime, warnings)
    }
}
