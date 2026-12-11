package com.pocketengine.core

/** A business rule violation with a Vietnamese, user-facing message. */
class DomainException(message: String) : RuntimeException(message)

fun requireDomain(condition: Boolean, message: String) {
    if (!condition) throw DomainException(message)
}
