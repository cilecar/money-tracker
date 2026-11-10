package app.moneytracker.domain.capture

import app.moneytracker.domain.model.CurrencyCode
import app.moneytracker.domain.model.Money
import java.util.Currency
import javax.inject.Inject

/**
 * Google Wallet (Google Pay): заголовок — мерчант, текст — «RSD1,600 with Bybit Mastercard ••1234».
 * Формат суммы зависит от языка телефона: «RSD1,600», «1.600 RSD», «RSD 1.600,00», «€12.50», «1 250,00 ₽» —
 * поэтому валюта ищется и до, и после числа, а само число разбирает [Money.parse] (он отличает
 * разделитель тысяч от десятичного). Версия для экрана блокировки («Purchase complete / View the details»)
 * суммы не содержит и пропускается.
 *
 * Валюта вне RSD/EUR/RUB (покупка за границей или в иностранном интернет-магазине) даёт покупку
 * с [ForeignAmount] вместо суммы.
 */
class GoogleWalletParser @Inject constructor() : NotificationParser {
    override val packageName: String = PACKAGE

    override fun parse(notification: RawNotification): ParsedPurchase? {
        val merchant = notification.title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val text = listOfNotNull(notification.text, notification.bigText).joinToString(" ")
        // Валюта до числа («RSD1,600», «€12.50») или после («1.600 RSD»); берём то, что встретилось раньше.
        val (code, number) = listOfNotNull(
            PREFIX.find(text)?.let { it.range.first to (it.groupValues[1] to it.groupValues[2]) },
            SUFFIX.find(text)?.let { it.range.first to (it.groupValues[2] to it.groupValues[1]) },
        ).minByOrNull { it.first }?.second ?: return null
        val currency = currencyOf(code)
        val amount: Money
        val foreign: ForeignAmount?
        if (currency != null) {
            amount = Money.parse(number, currency)?.takeIf { it.minor > 0 } ?: return null
            foreign = null
        } else {
            // Валюту вне RSD/EUR/RUB приложение не хранит, но покупку не теряем: сумму в валюте счёта введёт пользователь.
            val iso = foreignCodeOf(code) ?: return null
            val minor = Money.parseMinor(number)?.takeIf { it > 0 } ?: return null
            amount = ForeignAmount.PLACEHOLDER
            foreign = ForeignAmount(iso, minor)
        }
        return ParsedPurchase(
            source = PACKAGE,
            amount = amount,
            merchant = merchant,
            cardSuffix = CARD.find(text)?.groupValues?.get(1),
            occurredAt = notification.postedAt,
            notificationKey = notification.key,
            foreign = foreign,
        )
    }

    private fun currencyOf(code: String): CurrencyCode? = when (code.lowercase().trimEnd('.')) {
        "rsd", "дин", "din" -> CurrencyCode.RSD
        "eur", "€" -> CurrencyCode.EUR
        "rub", "₽", "руб" -> CurrencyCode.RUB
        else -> null
    }

    /** Код ISO 4217 для валюты, которой нет в приложении; null — это не валюта, а слово рядом с числом. */
    private fun foreignCodeOf(code: String): String? = when (code) {
        "$" -> "USD"
        "£" -> "GBP"
        else -> code.takeIf { it in ISO_CODES }
    }

    companion object {
        const val PACKAGE = "com.google.android.apps.walletnfcrel"

        /** Валюты приложения и символы — в любом регистре («din», «Дин.»). */
        private const val KNOWN = """(?iu:RSD|EUR|RUB|€|₽|\$|£|дин\.?|din\.?|руб\.?)"""
        /**
         * Любая другая валюта — только заглавным трёхбуквенным кодом, не частью слова: иначе «1,600 with»
         * читалось бы как сумма в «WIT». Настоящий ли это код, проверяет [foreignCodeOf].
         */
        private const val ISO = """(?<![\p{L}])[A-Z]{3}(?![\p{L}])"""
        private const val CUR = """$KNOWN|$ISO"""
        // Число: группы по 3 через пробел/точку/запятую и необязательные 1–2 десятичных знака.
        private const val NUM = """\d{1,3}(?:[\s\u00A0\u202F.,]\d{3})+(?:[.,]\d{1,2})?|\d+(?:[.,]\d{1,2})?"""
        // Между валютой и числом бывает неразрывный пробел (ru: «1 250,00 ₽») — \s в Java его не ловит.
        private const val GAP = """[\s\u00A0\u202F]?"""
        private val PREFIX = Regex("""($CUR)$GAP($NUM)""")
        private val SUFFIX = Regex("""($NUM)$GAP($CUR)""")
        private val ISO_CODES: Set<String> = Currency.getAvailableCurrencies().map { it.currencyCode }.toSet()
        private val CARD = Regex("""[•·*]{2,}\s?(\d{4})""")
    }
}
