package com.insane.cortexai

private val RXC = java.util.concurrent.ConcurrentHashMap<String, Regex>()

/** Регулярные выражения компилируются один раз — разбор команд занимает доли миллисекунды. */
fun rx(p: String): Regex = RXC.getOrPut(p) { Regex(p) }
