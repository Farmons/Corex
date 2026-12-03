package com.insane.cortexai

/** Единая точка входа: текст (из чата или голоса) → локальная команда или ИИ → ответ. */
object Assistant {
    @Volatile var busy = false
    @Volatile private var busyAt = 0L
    @Volatile private var lastOut = ""
    @Volatile var cancelFlag = false
    @Volatile var talkLoop = false

    private val STOP = setOf("стоп", "отмена", "отмени", "хватит", "остановись", "stop", "cancel")

    fun submit(text: String, voice: Boolean = false, addUser: Boolean = true) {
        val t = text.trim()
        if (t.isEmpty()) return
        if (busy && System.currentTimeMillis() - busyAt > 45000) { cancel(); busy = false }
        if (busy) {
            if (Tx.lc(t).trim(' ', '.', '!') in STOP) cancel()
            else Island.show("Ещё выполняю прошлую команду… Скажите «стоп», чтобы прервать.", -1, true, 3000)
            return
        }
        if (addUser) ChatStore.add(Msg("user", t))
        busy = true
        busyAt = System.currentTimeMillis()
        cancelFlag = false
        ChatStore.changed()
        lastOut = ""
        Runner.exec {
            try {
                process(t, voice)
            } catch (e: Throwable) {
                reply("Ошибка: " + (e.message ?: e.toString()), voice, null)
            } finally {
                try { History.add(t, lastOut) } catch (e: Throwable) { }
                busy = false
                ChatStore.changed()
            }
        }
    }

    fun cancel() {
        cancelFlag = true
        talkLoop = false
        Ai.abort()
        Voice.stopSpeaking()
    }

    fun confirm(yes: Boolean) {
        val p = Router.pending ?: return
        Router.pending = null
        if (busy) return
        busy = true
        cancelFlag = false
        ChatStore.changed()
        Runner.exec {
            try {
                reply(if (yes) p.action() else "Хорошо, отменил.", false, null)
            } catch (e: Throwable) {
                reply("Ошибка: " + (e.message ?: e.toString()), false, null)
            } finally {
                busy = false
                ChatStore.changed()
            }
        }
    }

    private fun process(t: String, voice: Boolean) {
        Lock.current = t
        // Полный ИИ-режим: свои фразы пользователя и «стоп/отмена» — сразу, всё остальное понимает ИИ с доступом к телефону
        if (Prefs.aiFirst && Ai.ready() && Prefs.agentTools) {
            val own = Router.ownCommand(t)
            if (own != null) { reply(own.text, voice, own.confirm); return }
            try {
                askAi(t, voice)
            } catch (e: Exception) {
                // ИИ недоступен (нет интернета, лимит) и ещё ничего не сделал — выполняем командой без ИИ
                val r = if (!Agent.acted && !cancelFlag) Router.route(t) else null
                if (r != null) reply(r.text, voice, r.confirm) else throw e
            }
            return
        }
        val r = Router.route(t)
        if (r != null) {
            reply(r.text, voice, r.confirm)
            if (r.ai != null && !cancelFlag && Ai.ready()) askAi(r.ai, voice)
            return
        }
        askAi(t, voice)
    }

    private fun askAi(prompt: String, voice: Boolean) {
        if (!Ai.ready()) {
            reply("Не удалось разобрать команду. Для свободных вопросов и сложных задач укажите ключ ИИ: Настройки → ИИ. А список локальных команд — «Что ты умеешь».", voice, null)
            return
        }
        Island.show("Думаю…", -1, true)
        if (Agent.needsTools(prompt)) {
            val ans = Agent.run(prompt) { s -> Island.show(s, -1, true) }
            if (!cancelFlag) reply(ans, voice, null)
        } else {
            fastAnswer(prompt, voice)
        }
    }

    /** Быстрый путь для вопросов: ответ печатается по мере генерации. */
    private fun fastAnswer(prompt: String, voice: Boolean) {
        val msgs = Agent.baseMessages(prompt, false)
        val m = Msg("assistant", "")
        m.streaming = true
        ChatStore.add(m)
        var err: String? = null
        try {
            val full = Agent.streamAnswer(msgs) { d -> m.text = m.text + d; ChatStore.stream(m) }
            if (full.isNotBlank()) m.text = full
        } catch (e: Exception) {
            err = if (cancelFlag) null else (e.message ?: e.toString())
        }
        m.streaming = false
        if (m.text.isBlank()) m.text = if (err != null) "Ошибка: $err" else if (cancelFlag) "Остановлено." else "Пустой ответ."
        else if (err != null) m.text = m.text + "\n\n(ответ прерван: $err)"
        ChatStore.save(ChatStore.cur)
        ChatStore.changed()
        lastOut = m.text
        Island.result(m.text)
        speakIf(m.text, voice, null)
    }

    private fun spoken(t: String): String {
        var s = t.replace(rx("```[\\s\\S]*?```"), " ").replace(rx("[*_`#>•]"), "").replace(rx("\\s+"), " ").trim()
        if (s.length > 450) s = s.substring(0, 450) + "…"
        return s
    }

    private fun speakIf(text: String, voice: Boolean, confirm: Confirm?) {
        Voice.expectFollowUp = confirm != null
        if (voice || Prefs.speak) {
            Voice.say(spoken(if (confirm != null) confirm.question else text)) {
                if (talkLoop && Prefs.contDialog && !cancelFlag) Voice.listenOnce { x -> if (x.isNotBlank()) submit(x, true) else talkLoop = false }
            }
        }
    }

    fun reply(text: String, voice: Boolean, confirm: Confirm?) {
        lastOut = if (lastOut.isEmpty()) text else lastOut + " " + text
        val m = Msg("assistant", text)
        m.confirm = confirm
        if (confirm != null) Router.pending = confirm
        ChatStore.add(m)
        Island.result(text)
        speakIf(text, voice, confirm)
    }
}
