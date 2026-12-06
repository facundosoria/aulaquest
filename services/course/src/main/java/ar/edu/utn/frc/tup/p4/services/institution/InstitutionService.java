package ar.edu.utn.frc.tup.p4.services.institution;

import ar.edu.utn.frc.tup.p4.dtos.InstitutionResponseDto;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.repositories.InstitutionRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/** Manages Institution queries. */
@Service
public class InstitutionService {

    /** Institution persistence access. */
    private final InstitutionRepository institutionRepository;

    /**
     * Creates the service with its persistence dependency.
     *
     * @param repository institution persistence access
     */
    public InstitutionService(InstitutionRepository repository) {
        this.institutionRepository = repository;
    }

    /**
     * Gets an active institution by its exact name.
     *
     * @param name institution name
     * @return the institution response
     */
    @Transactional(readOnly = true)
    public InstitutionResponseDto getByName(String name) {
        if (!StringUtils.hasText(name)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "name must not be blank");
        }
        Institution institution = institutionRepository.findByNameAndActiveTrue(name.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Institution not found"));
        return new InstitutionResponseDto().id(institution.getId()).name(institution.getName());
    }
}
