# Spec Delta

## ADDED Requirements

### Requirement: Expanded Pain Management Procedure Seed Fixtures for Elena Vance
`DemoFhirSeedBundleBuilder` SHALL seed `mock-proc-elena-mbb` (`Diagnostic L4–L5 Medial Branch Block`, `status=completed`, `-45d`, performer `Dr. Priya Nair, MD`, location `Jefferson Pain Center`) for `Elena Vance` (`mock-elena-vance`) while preserving `mock-proc-elena-esi` and `mock-proc-elena-colonoscopy`, bringing her seeded `Procedure` count from 2 to 3.

#### Scenario: Demo personas cover populated and empty Pain Procedures states
- **WHEN** the seeded HAPI FHIR R4 demo bundle is evaluated by `PainProcedureService`
- **THEN** `Elena Vance` resolves to 2 matched pain procedures sorted newest-first (`Diagnostic L4–L5 Medial Branch Block` then `Lumbar Epidural Steroid Injection`, excluding `Screening Colonoscopy`), `Robert Chen` matches `Discogram` while excluding `Appendectomy`, and `Jordan Ellis` and `Maya Brooks` resolve to 0 matched pain procedures
