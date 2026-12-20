# Automate flow, notification, and data semantics — verified supplement

Primary catalogue: https://llamalab.com/automate/doc/block/index.html
Research date: 2026-12-18

## Fiber and flow semantics

### Subroutine
- Executes a subset of blocks in a new fiber and waits for it to stop, optionally returning results.
- Calling fiber pauses; subroutine fiber proceeds immediately.
- NEW outcome belongs to the new subroutine fiber; OK belongs to the calling fiber.
- Subroutine variables are cloned and independent; only explicitly returned variables are copied back.
- The subroutine stops with its calling fiber. Reconnecting NEW to the parent's main path can cause exponential fiber creation (recursion).
Source: https://llamalab.com/automate/doc/block/subroutine.html

### Fork
- Creates a child fiber by copying current state; parent and child both proceed immediately and run simultaneously.
- NEW executes in child; OK executes in parent.
- Child and parent variables are independent clones.
- Child can be stopped by parent using Fiber stop; Stop with parent is configurable.
- Child-fiber URI is assigned in parent; parent-fiber URI in child. NEW should not reconnect to parent main path because it can multiply fibers exponentially.
Source: https://llamalab.com/automate/doc/block/fork.html

### Flow start
- Starts another flow at a specific beginning block and proceeds immediately.
- Flow URI is installation-specific; shared flows should use Flow beginning pick instead of hard-coded URIs.
- Supports Stop with parent, a payload passed to Flow beginning, and a Fiber URI output for the new child.
Source: https://llamalab.com/automate/doc/block/flow_start.html

## Notification semantics

### Notification posted
- Decision block supports Immediately (inspect currently posted notifications) and When transition (wait until a notification is posted/updated for YES or removed for NO).
- Filters include package, channel ID, title glob, excluded flags, visibility, and optional picture output path.
- Index supports iterating matching currently posted notifications; notifications can be skipped or repeated if the set changes during iteration.
- Outputs include package, channel ID, title, message, ticker text, person URI array, category, timestamp, extras dictionary, action-label array, notification ID, removal reason, and deprecated addition texts.
- Android 16 groups app notifications by default, creating summary notifications that may need exclusion flags.
- Removal reasons distinguish click, user dismissal, app cancellation, snooze, timeout, channel removal, and other system causes.
Source: https://llamalab.com/automate/doc/block/notification_posted.html

### Notification interact
- Action block interacts with a status-bar notification by action and notification ID.
- Additional action arguments can include RemoteInput quick-reply text on Android 5+.
- Proceeds immediately.
Source: https://llamalab.com/automate/doc/block/notification_interact.html

## Expressions and containers

### Expression true
- Decision block evaluates an expression and routes according to whether it evaluates true; proceeds immediately.
- Truth semantics are delegated to Automate's documented logical operators; do not substitute Kotlin truthiness without a compatibility layer.
Source: https://llamalab.com/automate/doc/block/expression_decision.html

### Array add
- Inserts a value at an index and shifts existing elements right.
- Empty/null index appends; index greater than array length pads with nulls.
- If target variable is not already an array, a new array is assigned.
- Proceeds immediately.
Source: https://llamalab.com/automate/doc/block/array_add.html

### Dictionary put
- Associates a text key with a value and conversion type; replaces an existing key.
- If target variable is not a dictionary, a new dictionary is assigned.
- Outputs the replaced value; proceeds immediately.
Source: https://llamalab.com/automate/doc/block/dictionary_put.html

## Implementation consequences

- Model fibers as independent execution contexts with cloned variable maps and explicit returned-variable transfer for subroutines.
- Distinguish subroutine call/join semantics from fork-and-continue semantics.
- Preserve parent/child relationships, stop-with-parent behavior, and fiber URIs.
- Notification event storage must support more than package/category if Automate parity is intended. Capture only with explicit user consent and provide privacy controls; do not silently collect notification bodies or extras.
- Notification matching needs current-state enumeration and transition/removal semantics, filters, index iteration, and action dispatch. The existing metadata-only listener is intentionally narrower.
- Expression evaluation needs Automate-specific logical truth rules and conversion semantics.
- Arrays and dictionaries must be typed recursive values, not flattened strings; preserve null padding and replaced-value outputs.