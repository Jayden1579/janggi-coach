package kr.janggicoach.core

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** 화면에 그대로 보여 줄 수 있는 문구를 담은 오류 */
class CoachApiException(message: String, val retryable: Boolean = false) : IOException(message)

enum class CoachModel(val id: String, val label: String, val description: String, val thinking: String?) {
    LITE("gemini-3.5-flash-lite", "기본", "빠르고 저렴함", null),
    STANDARD("gemini-4-hydrogen", "고급", "문장이 더 자연스럽지만 느리고 비쌈", "low"),
}

/** Gemini API에 요청을 보내고 답을 받는다. 오류는 화면에 보여 줄 수 있는 말로 바꾼다. */
class GeminiClient(
    private val apiKey: String,
    private val model: CoachModel,
    private val baseUrl: String = GeminiCoach.DEFAULT_URL,
    /** 1분 한도에 걸렸을 때 쉬었다가 다시 보낼 간격 */
    private val waitsMs: List<Long> = listOf(4_000, 8_000, 15_000),
) {
    private class BusyException(val retryMs: Long?) : IOException()

    fun generate(body: JSONObject): JSONObject {
        model.thinking?.let {
            val config = body.optJSONObject("generationConfig") ?: JSONObject().also { c -> body.put("generationConfig", c) }
            config.put("thinkingConfig", JSONObject().put("thinkingLevel", it))
        }
        for (wait in waitsMs) {
            try {
                return send(body)
            } catch (e: BusyException) {
                Thread.sleep(maxOf(wait, minOf(e.retryMs ?: 0, 20_000)))
            }
        }
        return try { send(body) } catch (e: BusyException) { throw CoachApiException("짧은 시간에 너무 많이 물었습니다. 1분쯤 뒤에 다시 시도해 주세요.", true) }
    }

    private fun send(body: JSONObject): JSONObject {
        val conn = URL("$baseUrl/v1beta/models/${model.id}:generateContent").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            if (code != 200) {
                val text = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code == 429 && !text.contains("PerDay") && !text.contains("spending cap")) {
                    throw BusyException(Regex("\"retryDelay\"\\s*:\\s*\"([\\d.]+)s\"").find(text)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toLong() })
                }
                throw httpError(code, text)
            }
            return JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: JSONException) {
            throw CoachApiException("AI 코치의 답을 읽지 못했습니다.", true)
        } catch (e: UnknownHostException) {
            throw CoachApiException("인터넷에 연결되어 있지 않습니다.", true)
        } catch (e: SocketTimeoutException) {
            throw CoachApiException("AI 코치의 응답이 늦습니다. 잠시 후 다시 시도해 주세요.", true)
        } catch (e: CoachApiException) {
            throw e
        } catch (e: BusyException) {
            throw e
        } catch (e: IOException) {
            throw CoachApiException("AI 코치에 연결하지 못했습니다.", true)
        } finally {
            conn.disconnect()
        }
    }

    private fun httpError(code: Int, body: String): CoachApiException = when {
        code == 401 || code == 403 || body.contains("API_KEY_INVALID") || body.contains("API key not valid") ->
            CoachApiException("API 키가 올바르지 않습니다. 설정에서 다시 확인해 주세요.")
        body.contains("spending cap") -> CoachApiException("이번 달 Gemini 지출 한도를 다 썼습니다. Google AI Studio의 Spend 화면에서 한도를 올리거나 다음 달에 다시 시도해 주세요.")
        code == 429 -> CoachApiException("오늘의 Gemini 사용 한도를 다 썼습니다. 내일 다시 시도하거나 설정에서 다른 모델을 골라 주세요.", true)
        code == 404 -> CoachApiException("선택한 AI 모델을 쓸 수 없습니다. 설정에서 다른 모델을 골라 주세요.")
        code >= 500 -> CoachApiException("AI 서버가 잠시 응답하지 않습니다.", true)
        else -> CoachApiException("AI 코치 요청이 거절되었습니다(오류 $code).")
    }
}

/**
 * 전술 분석기가 만든 사실(JSON)을 한국어 해설로 다듬는다.
 * 답이 돌아오면 사실에 없는 좌표나 기물이 섞였는지 검사하고, 섞였으면 한 번 더 시도한 뒤 포기한다.
 */
class GeminiCoach(private val client: GeminiClient) {
    constructor(apiKey: String, model: CoachModel = CoachModel.LITE, baseUrl: String = DEFAULT_URL) : this(GeminiClient(apiKey, model, baseUrl))

    /** 사실만으로 쓴 해설. 검사를 두 번 통과하지 못하면 null이다. */
    fun explain(report: CoachReport, level: Difficulty): Explanation? {
        val facts = report.facts.toString()
        var note = ""
        repeat(2) {
            val e = parse(request(systemPrompt(report.kind, level), "사실 JSON:\n$facts$note"))
            val wrong = FactGuard.violations(facts, (listOf(e.headline) + e.sections).joinToString("\n"))
            if (wrong.isEmpty()) return e
            note = "\n\n직전 답에는 JSON에 없는 내용(${wrong.joinToString(", ")})이 있었다. JSON의 좌표와 기물만 써서 다시 쓰라."
        }
        return null
    }

    /** 키와 모델이 실제로 동작하는지 짧게 확인한다. */
    fun ping() {
        request("한 단어로만 답하라.", "JSON의 네 칸을 모두 '확인'으로 채워라.")
    }

    private fun systemPrompt(kind: ReportKind, level: Difficulty): String = buildString {
        appendLine("너는 한국 장기를 가르치는 다정하고 정확한 코치다. 엔진과 분석 코드가 계산한 사실 JSON을 받아 배우는 사람에게 한국어 존댓말로 설명한다.")
        appendLine("반드시 지킬 규칙:")
        appendLine("1. JSON에 적힌 사실만 쓴다. JSON에 없는 수, 기물, 좌표, 위협, 결과를 추측하거나 지어내지 않는다.")
        appendLine("2. 기물은 JSON과 똑같이 '우리 57 졸', '상대 53 포'처럼 좌표와 이름을 붙여 쓴다. 좌표를 바꾸거나 새로 만들지 않는다.")
        appendLine("3. 우리 기물과 상대 기물을 뒤바꾸지 않는다. '우리'는 배우는 사람이다.")
        appendLine("4. JSON 항목 이름, 엔진, 승률 같은 내부 표현은 말하지 않는다. 별표나 샵 같은 서식 기호도 쓰지 않는다.")
        appendLine("5. 사실을 나열하지 말고 왜 그런지 이어지게 풀어 쓴다. 각 칸은 1~3문장으로 짧게 쓴다.")
        appendLine("출력 칸:")
        appendLine("- headline: " + if (kind == ReportKind.RECOMMEND) "추천 수를 권하는 한 문장. 예) \"30 마를 48로 올리세요.\"" else "둔 수의 문제를 짚는 한 문장")
        kind.sections.forEachIndexed { i, s -> appendLine("- part${i + 1}: $s") }
        append("배우는 사람의 수준: ${level.label}. ")
        append(
            when (level) {
                Difficulty.BEGINNER -> "장기 용어는 피하고, 꼭 필요하면 바로 뒤에 쉬운 말로 풀이한다. 가장 중요한 이유 하나에 집중한다."
                Difficulty.ELEMENTARY -> "멱, 포 다리, 합졸 같은 기본 용어는 쓰되 처음 나올 때 짧게 풀이한다."
                Difficulty.INTERMEDIATE -> "장기 용어를 자연스럽게 쓰고 다음 진행까지 연결해 설명한다."
                Difficulty.ADVANCED -> "용어를 자유롭게 쓰고 후보수 비교와 예상 진행을 중심으로 간결하게 설명한다."
            }
        )
    }

    private fun request(system: String, user: String): String {
        val fields = listOf("headline", "part1", "part2", "part3")
        val schema = JSONObject()
            .put("type", "OBJECT")
            .put("properties", JSONObject().apply { fields.forEach { put(it, JSONObject().put("type", "STRING")) } })
            .put("required", JSONArray(fields))
            .put("propertyOrdering", JSONArray(fields))
        val config = JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema)
        val body = JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", user)))))
            .put("generationConfig", config)

        return client.generate(body).toString()
    }

    private fun parse(response: String): Explanation = try {
        val parts = JSONObject(response).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
        val text = (0 until parts.length()).map { parts.getJSONObject(it) }
            .filterNot { it.optBoolean("thought") }.joinToString("") { it.optString("text") }
        val o = JSONObject(text)
        val e = Explanation(
            o.getString("headline").trim(),
            listOf(o.getString("part1").trim(), o.getString("part2").trim(), o.getString("part3").trim()),
            fromAi = true,
        )
        if (e.headline.isEmpty() || e.sections.any { it.isEmpty() }) throw JSONException("빈 칸")
        e
    } catch (e: JSONException) {
        throw CoachApiException("AI 코치의 답을 읽지 못했습니다.", true)
    }

    companion object {
        const val DEFAULT_URL = "https://generativelanguage.googleapis.com"
    }
}

/** LLM의 답이 사실 JSON을 벗어났는지 검사한다. */
object FactGuard {
    private const val NAMES = "차|포|마|상(?!대)|사(?!이|용)|졸|병|궁"
    private val coordinate = Regex("(?<!\\d)([1-9][0-9])(?!\\d)(?!\\s*(?:점|곳|수|개|번째|%|칸))")
    private val piece = Regex("(?<!\\d)([1-9][0-9])\\s*(?:번\\s*)?(?:자리의\\s*)?($NAMES)")
    private val sided = Regex("(우리|상대)(?:의|가|는)?\\s*([1-9][0-9])\\s*(?:번\\s*)?(?:자리의\\s*)?($NAMES)")

    // "28 마를 47로", "28 차로 상대 58 포를"처럼 수를 말하는 꼴
    private val step = Regex("([1-9][0-9])\\s*($NAMES)(?:을|를|이|가|은|는)?\\s*([1-9][0-9])\\s*(?:자리)?(?:으로|로)")
    private val take = Regex("([1-9][0-9])\\s*($NAMES)(?:으로|로|이|가)\\s*(?:우리|상대)?(?:의|가)?\\s*([1-9][0-9])\\s*(?:$NAMES)(?:을|를)")
    private val percent = Regex("(\\d+)\\s*(?:%|퍼센트)")

    /** 대화의 답에는 말로 적은 수와 확률까지 사실에 있는지 본다. */
    fun chatViolations(facts: String, answer: String): List<String> {
        fun moves(t: String) = (step.findAll(t) + take.findAll(t)).map { "${it.groupValues[1]} ${it.groupValues[2]}→${it.groupValues[3]}" }.toSet()
        fun rates(t: String) = percent.findAll(t).map { it.groupValues[1] + "%" }.toSet()
        return violations(facts, answer) + (moves(answer) - moves(facts)) + (rates(answer) - rates(facts))
    }

    fun violations(facts: String, answer: String): List<String> {
        val coords = coordinate.findAll(facts).map { it.groupValues[1] }.toSet()
        val pieces = piece.findAll(facts).map { it.groupValues[1] + " " + it.groupValues[2] }.toSet()
        val sides = sided.findAll(facts).map { "${it.groupValues[1]} ${it.groupValues[2]} ${it.groupValues[3]}" }.toSet()
        val out = LinkedHashSet<String>()
        coordinate.findAll(answer).map { it.groupValues[1] }.filterTo(out) { it !in coords }
        piece.findAll(answer).map { it.groupValues[1] + " " + it.groupValues[2] }.filterTo(out) { it !in pieces }
        sided.findAll(answer).map { "${it.groupValues[1]} ${it.groupValues[2]} ${it.groupValues[3]}" }.filterTo(out) { it !in sides }
        return out.toList()
    }
}
