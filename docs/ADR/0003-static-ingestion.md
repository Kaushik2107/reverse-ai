# ADR 0003: initial local source ingestion boundary

M1 starts with a library that accepts a trusted, approved local Git object directory and exact 40-character commit SHA. No network cloning, working-tree checkout, hooks, build scripts or target code execution occur. This library is not exposed as a public arbitrary-path API; authorization remains the responsibility of its future workflow caller. Only synthetic repositories are used in current tests.

JavaParser 3.29.0 and JGit 7.8.1.202611041320-r versions were read from their Maven Central release metadata before pinning. Parsing currently selects Java 21 syntax, independent of the Java 23 host/build runtime; newer or malformed syntax is labeled PARSE_FAILED. Symbols are syntactic declarations; resolved call graphs and persisted chunks are pending. Manifest traversal is bounded and linear; no full-source LLM submission occurs.

JGit 8.0.0 was rejected by compilation because it requires Java 25; the published JGit 7 maintenance release was selected for Java 23 compatibility. Static analyzer and Temporal integrations remain unimplemented. This slice does not emit findings or imply M1 completion.

