# Development Rules & Engineering Standards

These rules govern all development in the Tender Intelligence System repository.

## 1. Architectural Boundaries
1. **Modular Monolith First:** Keep all components in a clean, cohesive Spring Boot 3 modular monolith. Do not introduce distributed infrastructure (microservices, message brokers, orchestration clusters) unless strictly justified.
2. **Strict Layer Separation:**
   - REST controllers handle HTTP request/response mapping and input validation only.
   - Business and extraction logic live in dedicated `@Service` / domain components.
   - DTOs and API response records remain separate from internal extraction/domain models and JPA entities.
3. **No Premature Scaffolding:** Only create packages, classes, dependencies, and configuration when actively required by the current phase.

## 2. Domain & Data Integrity Rules
4. **Zero Hardcoding:** Never hardcode tender identifiers, filenames, page numbers, pump tags, expected parameter values, or sample-specific rules.
5. **No Fabricated Data:** Unspecified or missing fields must be represented explicitly (e.g., `NOT_STATED`), never invented or guessed.
6. **Mandatory Source Traceability:** Every extracted parameter, condition, and warning must retain source document and location metadata (page, clause, table, worksheet, or cell).
7. **Equipment Isolation:** Never merge pumps with auxiliary equipment (valves, cranes, blowers, panels, pipes).
8. **Preserve Conflicts & Amendments:** Retain both original and amended values during corrigendum and precedence resolution; never silently overwrite conflicting data.

## 3. Code & Dependency Standards
9. **Java 21 Target:** Configure Maven compiler `--release 21` and use idiomatic Java 21 features (records, pattern matching, sealed types where appropriate).
10. **Justified Dependencies Only:** Every library added to `pom.xml` must serve a concrete requirement in the current phase.
11. **Explicit Exception Handling & Logging:** Use structured exception handling and meaningful SLF4J logs; never swallow exceptions silently.

## 4. Verification & Documentation Gates
12. **Verify Before Reporting:** Never claim a build, endpoint, or test passes without executing it after the final edit and observing the output.
13. **Keep Tests Honest:** Never delete, weaken, or skip failing tests to force a green build.
14. **Synchronized Tracking:** Update `TASK_TRACKER.md` and `DEVELOPMENT_LOG.md` at the completion of every milestone or phase.
