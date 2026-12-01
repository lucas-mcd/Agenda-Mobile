package br.app.nyx.domain

object Boleto {
    private fun mod10(s: String): Int {
        val sum =
            s.reversed()
                .mapIndexed { i, c ->
                    val n = c.digitToInt() * (if (i % 2 == 0) 2 else 1)
                    n / 10 + n % 10
                }
                .sum()
        return (10 - sum % 10) % 10
    }

    private fun mod11(s: String): Int {
        val rest = s.reversed().mapIndexed { i, c -> c.digitToInt() * (2 + i % 8) }.sum() % 11
        return if (rest < 2) 0 else 11 - rest
    }

    fun line(raw: String): String {
        if (raw.length != 44 || raw.any { it !in '0'..'9' }) return raw
        if (raw[0] == '8') {
            if (raw[2] !in "6789") return raw
            val check: (String) -> Int = if (raw[2] in "67") ::mod10 else ::mod11
            if (check(raw.removeRange(3, 4)) != raw[3].digitToInt()) return raw
            return raw.chunked(11).joinToString("") { it + check(it) }
        }
        val general =
            11 -
                raw.removeRange(4, 5)
                    .reversed()
                    .mapIndexed { i, c -> c.digitToInt() * (2 + i % 8) }
                    .sum() % 11
        if ((if (general in 2..9) general else 1) != raw[4].digitToInt()) return raw
        val fields =
            listOf(
                raw.take(4) + raw.substring(19, 24),
                raw.substring(24, 34),
                raw.substring(34, 44),
            )
        return fields.joinToString("") { it + mod10(it) } + raw[4] + raw.substring(5, 19)
    }
}
