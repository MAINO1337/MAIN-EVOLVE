# Automate expression and value compatibility requirements

Official references:
- https://llamalab.com/automate/doc/expression.html
- https://llamalab.com/automate/doc/value.html
- https://llamalab.com/automate/doc/variable.html
- https://llamalab.com/automate/doc/block/for_each.html
- https://llamalab.com/automate/doc/block/array_add.html
- https://llamalab.com/automate/doc/block/array_remove.html
- https://llamalab.com/automate/doc/block/array_set.html
- https://llamalab.com/automate/doc/block/dictionary_put.html
- https://llamalab.com/automate/doc/block/dictionary_remove.html

## Value system

Automate documents six primary value types: null, number, bigint, text, array, and dictionary. Number is IEEE-754 binary64 with exact integer representation only through 53 bits. Bigint supports larger signed integers but has limited integration. Arrays are heterogeneous and zero-indexed; negative indices count from the end. Dictionaries have text keys; non-text keys are converted to text, and entries may carry conversion types for inter-app communication.

Dictionary conversion types include Boolean, arrays/lists, Bundle, Byte, Char, ComponentName, numeric primitives, Intent, String, Uri and Uuid variants. These conversions are part of Intent/bundle interoperability and cannot be represented faithfully as plain strings.

Source: https://llamalab.com/automate/doc/value.html

## Expression language

Automate expression mode is distinct from constant mode. Documented expression classes include arithmetic, text, and logical expressions. Operators include arithmetic (+, -, *, /, //, %, unary -), bitwise (&, |, ^, ~, shifts), comparisons (=, !=, >, >=, <, <=), logical (&&, ||, !), and special operators (unary numeric +, unary/binary text ++, ternary ?:, length #, subscript []).

Important compatibility details:
- Arithmetic coerces non-numeric operands to numbers. Mixing number and bigint in arithmetic fails unless explicitly converted.
- Division by zero and remainder by zero have distinct number/bigint behavior (Infinity/NaN for number cases; bigint division/remainder by zero fail).
- Comparison returns numeric 1 or 0, not a Kotlin Boolean. Numeric and bigint comparison is permitted; comparing number to text returns 0.
- Logical truthiness: false values are null, numeric/bigint zero, NaN, empty text, empty array, and empty dictionary. Other values are true.
- Logical AND/OR return one of their operands, not normalized Boolean values.
- Unary ! returns numeric 1 or 0.
- Text concatenation uses ++; unary ++ converts to text.
- Length # supports text, array and dictionary; other values yield zero.
- Subscript on text returns a Unicode character code; array returns indexed element; dictionary returns value for key; unsupported receiver types yield null.
- Constant expressions may contain null and literals for number, bigint, text, array and dictionary.

Source: https://llamalab.com/automate/doc/expression.html

## Variables and concurrency

Variable names start with a letter and may then contain digits and connecting punctuation such as underscore. Names are case-insensitive. A variable is declared when named as a block output. Each running fiber has an independent set of user-declared variable values; use concurrency blocks to exchange values between fibers.

Built-ins include Infinity, NaN, Now (an immutable/idempotent Unix timestamp during evaluation of a block input), and Pi.

Source: https://llamalab.com/automate/doc/variable.html

## Container operations

- **For each** iterates arrays, dictionaries, text, or a numeric count. DO path executes per element/entry/character/iteration; OK executes when complete. DO path must loop back to the same block's IN. Iteration uses a shallow copy, so modifying the original container during iteration is supported. Outputs include entry value, index, and dictionary key; optional Until expression may use those outputs.
- **Array add** inserts and shifts following elements; null/empty index appends; an index beyond length pads with null. Unassigned/non-array variable becomes a new array.
- **Array remove** removes the indexed element, shifts later elements left, defaults to index zero, and outputs removed value.
- **Array set** replaces indexed element, appends for null/empty index, pads with null beyond current length.
- **Dictionary put** replaces the entry for a text key, supports conversion type, creates a dictionary if needed, and outputs replaced value.
- **Dictionary remove** removes a text key and outputs removed value; creates an empty dictionary if variable is not already a dictionary.

Sources: block pages linked above.

## MAINO EVOLVE implementation requirements

1. Implement a typed value algebra; do not coerce all imported values to strings.
2. Implement Automate truthiness and operand-returning logical operators exactly.
3. Preserve number versus bigint semantics, including overflow and division edge cases.
4. Implement case-insensitive variable lookup while preserving original spelling for display/import.
5. Model arrays/dictionaries as recursive heterogeneous containers with null support and conversion-type metadata.
6. Implement expression parsing with precedence, associativity, interpolation, literals, operators, built-ins and function calls as separate tested layers.
7. For-each must use shallow-snapshot iteration and explicit DO/OK loop semantics.
8. Keep source expression text even when parsed, so unsupported expressions can be shown and round-tripped without pretending they execute.
9. Add conformance tests for every operator, truthy/falsy value, index edge case, conversion type, and variable case-folding behavior.