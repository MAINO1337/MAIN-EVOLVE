package com.maino.evolve.engine

/**
 * Resolves explicit UI config expressions with the bounded Automate expression parser.
 * Prefix '=' evaluates an expression; '==' escapes a literal leading equals sign.
 */
internal object NexFlowUiConfigResolver {
    fun resolve(raw: String, variables: Map<String, String>): Result<String> = when {
        raw.startsWith("==") -> Result.success(raw.drop(1))
        raw.startsWith("=") -> runCatching {
            AutomateExpressionEvaluator.stringify(
                AutomateExpressionEvaluator.evaluate(raw.drop(1), variables)
            )
        }
        else -> Result.success(raw)
    }
}
