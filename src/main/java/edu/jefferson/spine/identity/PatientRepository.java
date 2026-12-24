package edu.jefferson.spine.identity;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data JPA repository for locally stored {@link PatientEntity} records.
 *
 * <p><strong>Data Provenance:</strong> Reads and writes local PostgreSQL table {@code patients}.
 */
public interface PatientRepository extends JpaRepository<PatientEntity, UUID> {

    /**
     * Looks up a patient row by Epic FHIR {@code Patient.id}.
     *
     * @param fhirPatientId non-null Epic FHIR {@code Patient.id}
     * @return matching patient entity if present locally
     */
    Optional<PatientEntity> findByFhirPatientId(String fhirPatientId);

    /**
     * Looks up a patient row by its MRN OID system URI and MRN value pair.
     *
     * @param mrnSystem non-blank MRN OID system URI
     * @param mrnValue non-blank MRN string value
     * @return matching patient entity if present locally
     */
    Optional<PatientEntity> findByMrnSystemAndMrnValue(String mrnSystem, String mrnValue);
}
