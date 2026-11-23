package com.defitracker.app.tradedesk.data.broker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Firmas de los tres brokers: vectores calculados con el codigo del escritorio
// (mexc.py / bitunix.py / bingx.py) para que el port firme igual.
// (V) docs/TRADE_DESK.md §9
class TradeSignersTest {

    @Test
    fun `mexc firma el query string`() {
        // GET: params ordenados por clave, sin nulos
        assertEquals(
            "symbol=BTC_USDT",
            TradeMexcSigner.queryString(mapOf("symbol" to "BTC_USDT", "page" to null))
        )
        assertEquals(
            "8438c2b3431a1d69432fa7940bdbb41ddb4b7c345bae21deadebcc5fb62ec6d9",
            TradeMexcSigner.sign(
                "mxcsecret",
                "mxckey",
                "1763000000000",
                "symbol=BTC_USDT"
            )
        )
    }

    @Test
    fun `mexc firma el body exacto del post`() {
        val body = "{\"symbol\":\"BTC_USDT\",\"price\":76830.5,\"vol\":2,\"side\":1," +
            "\"type\":5,\"openType\":1,\"leverage\":10,\"externalOid\":\"abcdef0123456789abcdef01\"}"
        assertEquals(
            "4576a6a9dbcb942e87c9eb26cc34fd5e2ac5a9e7ddd913687ce8a30ce0618897",
            TradeMexcSigner.sign("mxcsecret", "mxckey", "1763000000000", body)
        )
    }

    @Test
    fun `bitunix firma los params sin separadores`() {
        // con `&`/`=` el broker responde 10007 Signature Error
        assertEquals(
            "symbolsBTCUSDT",
            TradeBitunixSigner.concatParams(mapOf("symbols" to "BTCUSDT"))
        )
        assertEquals(
            "8886a422c661d9bf855c01d3e6c7f03bdf2ad389c0ab96982b9d715014a00ef4",
            TradeBitunixSigner.sign(
                "buSecret",
                "buKey",
                "abc123def456",
                "1763000000000",
                "symbolsBTCUSDT",
                ""
            )
        )
    }

    @Test
    fun `bingx ordena los params y pone el timestamp al final`() {
        val firmado = TradeBingxSigner.signedParams(
            "bxSecret",
            mapOf("symbol" to "BTC-USDT", "limit" to 50),
            "1763000000000"
        )
        // el query firmado es: limit=50&symbol=BTC-USDT&timestamp=...
        assertEquals(
            "62d3bfe2998ffbed75b5b75792d9736ffbbf89e46074639f29763bbcb2e275d6",
            firmado["signature"]
        )
        assertEquals("1763000000000", firmado["timestamp"])
        assertEquals("50", firmado["limit"])
        assertEquals("BTC-USDT", firmado["symbol"])
        // el timestamp va al final: no puede adelantarse a los otros params
        assertTrue(firmado.keys.last() == "signature")
    }
}
