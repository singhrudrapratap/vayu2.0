package com.example.vayuai

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class ApiManager {

    // API Key ab seedha code mein nahi, BuildConfig se aayegi (Secure approach)
    // Agar BuildConfig setup nahi hai, toh temporarily yahan string daal lena, but avoid it in production!
    private val NEWS_API_KEY = BuildConfig.NEWS_API_KEY
    private val USE_RSS_FALLBACK = true

    // ========== WEATHER ==========
    fun getWeather(city: String, callback: (String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val encodedCity = URLEncoder.encode(city, "UTF-8")
                val url = URL("https://wttr.in/$encodedCity?format=%C+%t+%w+%h")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "VayuAI/1.0")
                connection.connectTimeout = 10000
                connection.readTimeout = 10000

                val responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }.trim()

                    val parts = response.split(" ")
                    val result = if (parts.size >= 2) {
                        val condition = parts[0]
                        val temp = parts[1]
                        "Sir, $city mein mausam: $condition, temperature $temp. Aaj achha din hai!"
                    } else {
                        "Sir, $city ka mausam: $response"
                    }
                    withContext(Dispatchers.Main) { callback(result) }
                } else {
                    val fallback = "Sir, $city ka mausam check nahi ho paya. Internet check karein."
                    withContext(Dispatchers.Main) { callback(fallback) }
                }
                connection.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
                val error = "Sir, mausam check karne mein problem aa rahi hai: ${e.message}"
                withContext(Dispatchers.Main) { callback(error) }
            }
        }
    }

    // ========== NEWS ==========
    fun getNews(callback: (String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (NEWS_API_KEY.isNotEmpty() && NEWS_API_KEY != "YOUR_NEWSAPI_KEY") {
                    val url = URL("https://newsapi.org/v2/top-headlines?country=in&apiKey=$NEWS_API_KEY&pageSize=5")
                    val connection = url.openConnection() as HttpURLConnection
                    connection.requestMethod = "GET"
                    connection.setRequestProperty("User-Agent", "VayuAI/1.0")
                    connection.connectTimeout = 10000
                    connection.readTimeout = 10000

                    if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                        val response = connection.inputStream.bufferedReader().use { it.readText() }
                        val json = JSONObject(response)
                        val articles = json.getJSONArray("articles")

                        if (articles.length() > 0) {
                            val newsBuilder = StringBuilder("Aaj ki top khabrein:\n\n")
                            val count = minOf(articles.length(), 5)

                            for (i in 0 until count) {
                                val article = articles.getJSONObject(i)
                                val title = article.optString("title", "No Title")
                                newsBuilder.append("${i + 1}. $title\n")
                            }

                            withContext(Dispatchers.Main) { callback(newsBuilder.toString()) }
                            connection.disconnect()
                            return@launch
                        }
                    }
                    connection.disconnect()
                }

                if (USE_RSS_FALLBACK) {
                    getNewsFromRSS(callback)
                } else {
                    withContext(Dispatchers.Main) { callback("Sir, news API setup nahi hai.") }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                if (USE_RSS_FALLBACK) {
                    getNewsFromRSS(callback)
                } else {
                    withContext(Dispatchers.Main) { callback("Sir, news load karne mein error: ${e.message}") }
                }
            }
        }
    }

    private suspend fun getNewsFromRSS(callback: (String) -> Unit) {
        try {
            val url = URL("https://feeds.bbci.co.uk/hindi/rss.xml")
            val connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "VayuAI/1.0")
            connection.connectTimeout = 10000
            connection.readTimeout = 10000

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                val newsList = parseRSS(response)

                if (newsList.isNotEmpty()) {
                    val newsBuilder = StringBuilder("Aaj ki top khabrein (BBC Hindi):\n\n")
                    val count = minOf(newsList.size, 5)

                    for (i in 0 until count) {
                        newsBuilder.append("${i + 1}. ${newsList[i]}\n")
                    }
                    withContext(Dispatchers.Main) { callback(newsBuilder.toString()) }
                } else {
                    withContext(Dispatchers.Main) { callback("Sir, abhi khabrein load nahi ho pa rahi. Thodi der baad try karein.") }
                }
            } else {
                withContext(Dispatchers.Main) { callback(getStaticNews()) }
            }
            connection.disconnect()
        } catch (e: Exception) {
            e.printStackTrace()
            withContext(Dispatchers.Main) { callback(getStaticNews()) }
        }
    }

    private fun parseRSS(xml: String): List<String> {
        val titles = mutableListOf<String>()
        try {
            val itemRegex = "<title>(.*?)</title>".toRegex()
            val matches = itemRegex.findAll(xml)
            var count = 0
            for (match in matches) {
                if (count == 0) { count++; continue }
                val title = match.groupValues[1]
                    .replace("\"", "\"")
                    .replace("&amp;", "&")
                    .replace("'", "'")
                    .replace("<![CDATA[", "")
                    .replace("]]>", "")
                    .trim()

                if (title.isNotEmpty() && title.length > 10) titles.add(title)
                if (titles.size >= 5) break
            }
        } catch (e: Exception) { e.printStackTrace() }
        return titles
    }

    private fun getStaticNews(): String {
        return "Aaj ki khabrein load nahi ho pa rahi sir.\n\nKripya internet connection check karein."
    }

    // ========== JOKE ==========
    fun getJoke(callback: (String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://v2.jokeapi.dev/joke/Any?lang=en&blacklistFlags=nsfw,religious,political,racist,sexist,explicit")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "VayuAI/1.0")
                connection.connectTimeout = 10000
                connection.readTimeout = 10000

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(response)

                    val joke = if (json.optBoolean("error", false)) {
                        "Sir, joke load nahi ho paya. Thodi der baad try karein."
                    } else if (json.optString("type") == "single") {
                        json.optString("joke", "Joke nahi mila")
                    } else {
                        val setup = json.optString("setup", "")
                        val delivery = json.optString("delivery", "")
                        "$setup\n\n$delivery"
                    }
                    withContext(Dispatchers.Main) { callback(joke) }
                } else {
                    withContext(Dispatchers.Main) { callback(getFallbackJoke()) }
                }
                connection.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) { callback(getFallbackJoke()) }
            }
        }
    }

    private fun getFallbackJoke(): String {
        val fallbackJokes = listOf(
            "Sir, ek joke suniye: Ek programmer ki shaadi ho gayi. Ab uska life mein bhi bugs hain, aur biwi mein bhi! 😄",
            "Sir, Santa ne Banta se pucha: Tu itna late kaise ho gaya? Banta bola: Bhai, alarm ne bhi mujhe ignore kar diya! 😂",
            "Sir, ek chutkula: Teacher ne pucha - 2+2 kitne hote hain? Student bola - 5! Teacher ne kaha - galat. Student bola - aap hi ne toh kaha tha ki dare to be different! 🤣"
        )
        return fallbackJokes.random()
    }

    // ========== CRYPTO PRICES ==========
    fun getCryptoPrices(callback: (String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=inr&include_24hr_change=true")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "VayuAI/1.0")
                connection.connectTimeout = 10000
                connection.readTimeout = 10000

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(response)

                    val bitcoin = json.optJSONObject("bitcoin")
                    val ethereum = json.optJSONObject("ethereum")

                    val btcPrice = bitcoin?.optDouble("inr", 0.0) ?: 0.0
                    val btcChange = bitcoin?.optDouble("inr_24h_change", 0.0) ?: 0.0

                    val ethPrice = ethereum?.optDouble("inr", 0.0) ?: 0.0
                    val ethChange = ethereum?.optDouble("inr_24h_change", 0.0) ?: 0.0

                    val result = buildString {
                        append("Crypto Prices (INR):\n\n")
                        append("Bitcoin: ₹${String.format("%,.0f", btcPrice)}\n")
                        append("24h Change: ${String.format("%.2f", btcChange)}%\n\n")
                        append("Ethereum: ₹${String.format("%,.0f", ethPrice)}\n")
                        append("24h Change: ${String.format("%.2f", ethChange)}%")
                    }
                    withContext(Dispatchers.Main) { callback(result) }
                } else {
                    withContext(Dispatchers.Main) { callback("Sir, crypto prices load nahi ho pa rahe. Server busy hai.") }
                }
                connection.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) { callback("Sir, crypto check karne mein error: ${e.message}") }
            }
        }
    }

    // ========== EXCHANGE RATE ==========
    fun getExchangeRate(from: String, to: String, callback: (String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://api.frankfurter.app/latest?from=$from&to=$to")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "VayuAI/1.0")
                connection.connectTimeout = 10000
                connection.readTimeout = 10000

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(response)
                    val rates = json.optJSONObject("rates")
                    val rate = rates?.optDouble(to, 0.0) ?: 0.0

                    if (rate > 0) {
                        val result = "Sir, aaj ka exchange rate:\n\n1 $from = $rate $to\n\nYeh rate real-time update hoti rehti hai."
                        withContext(Dispatchers.Main) { callback(result) }
                    } else {
                        withContext(Dispatchers.Main) { callback("Sir, $from se $to ka rate nahi mil paya.") }
                    }
                } else {
                    val fallbackRate = if (from == "USD" && to == "INR") 83.5 else 1.0
                    withContext(Dispatchers.Main) { callback("Sir, approximate rate: 1 $from = $fallbackRate $to\n(Real-time data load nahi ho paya)") }
                }
                connection.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) { callback("Sir, exchange rate check karne mein error: ${e.message}") }
            }
        }
    }

    // ========== QUOTE / MOTIVATION ==========
    fun getQuote(callback: (String) -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val url = URL("https://api.quotable.io/random")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "VayuAI/1.0")
                connection.connectTimeout = 10000
                connection.readTimeout = 10000

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(response)

                    val content = json.optString("content", "Motivation nahi mila")
                    val author = json.optString("author", "Unknown")

                    val result = "\"$content\"\n\n- $author\n\nSir, aap bhi kuch bada karein, hum aapke saath hain! 💪"
                    withContext(Dispatchers.Main) { callback(result) }
                } else {
                    withContext(Dispatchers.Main) { callback(getFallbackQuote()) }
                }
                connection.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
                withContext(Dispatchers.Main) { callback(getFallbackQuote()) }
            }
        }
    }

    private fun getFallbackQuote(): String {
        val fallbackQuotes = listOf(
            "Success is not final, failure is not fatal: it is the courage to continue that counts.\n\n- Winston Churchill",
            "The only way to do great work is to love what you do.\n\n- Steve Jobs",
            "Believe you can and you're halfway there.\n\n- Theodore Roosevelt"
        )
        return fallbackQuotes.random() + "\n\nSir, aap bhi kuch bada karein! 💪"
    }
}