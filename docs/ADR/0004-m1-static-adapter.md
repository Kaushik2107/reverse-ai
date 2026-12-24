# ADR 0004: bounded source-only AST adapter for initial M1

The blueprint suggests SpotBugs or Semgrep. The initial capability is instead explicitly named java.static.literal.v1 and uses JavaParser AST traversal with two narrowly defined Java language rules: integral literal division/remainder by zero and negative literal array dimensions. It never builds target code. This reduces local dependencies and permits deterministic seeded/clean tests without enabling untrusted builds. It does not claim Semgrep or SpotBugs support.

The adapter is not a stub: it evaluates actual AST nodes from pinned Git object bytes, ignores comments/string literals and floating point division, and records file content digest, commit, line range, rule, version and language-specification oracle. Reachability and business severity are not established. All findings explicitly say STATIC; runtime is not verified. The current severity is a provisional static classification, not demonstrated business impact.

Validation: paired seeded/clean Git commits passed through actual Temporal activities and PostgreSQL; the browser exported the matching commit and finding. Independent compiled execution and broader analyzer comparison remain pending. Rule coverage is intentionally only two rule families, not general Java bug detection.
