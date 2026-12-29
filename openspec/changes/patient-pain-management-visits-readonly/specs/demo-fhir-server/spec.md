# Spec Delta

## ADDED Requirements

### Requirement: Pain Management Referral Seed Fixtures for Jordan Ellis
`DemoFhirSeedBundleBuilder` SHALL seed 1 active Pain Management `ServiceRequest` referral (`status=active`, targeting `Jefferson Pain Center`) and 1 `completed` Pain Management referral noise record (`status=completed`) for `Jordan Ellis` (`mock-jordan-ellis`) while keeping `Elena Vance`'s existing upcoming `Jefferson Pain Center` appointment (`Dr. Priya Nair, MD`) and leaving `Robert Chen` and `Maya Brooks` with zero Pain appointments or referrals.

#### Scenario: Demo personas cover all three Pain Management visit states
- **WHEN** the seeded HAPI FHIR R4 demo bundle is evaluated by `PainVisitService`
- **THEN** `Elena Vance` resolves to `VISIT_SCHEDULED` (1 upcoming `Jefferson Pain Center` visit), `Jordan Ellis` resolves to `READY_TO_SCHEDULE` (selecting the active Pain referral and ignoring the `completed` Pain referral), and `Robert Chen` and `Maya Brooks` resolve to `NOT_SCHEDULED` without affecting existing Spine Visits or Physical Therapy persona counts
