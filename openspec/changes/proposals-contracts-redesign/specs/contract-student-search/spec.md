## ADDED Requirements

### Requirement: Search contracts by student
`GET /api/contracts/me?q=` SHALL match the name of the other party or the name of any student of the contract, ignoring case and accents, combined with the filters that already exist. A contract SHALL appear once, however many of its students match, and the page total SHALL count it once. Pages SHALL be cut by the database.

#### Scenario: Student name
- **WHEN** the driver searches "ines" and a contract has the student "Inês Prado"
- **THEN** that contract is in the result

#### Scenario: Two students match
- **WHEN** both students of one contract match
- **THEN** the contract appears once and counts once

#### Scenario: Someone else's contract
- **WHEN** the student is in a contract the caller is not part of
- **THEN** it is not in the result
