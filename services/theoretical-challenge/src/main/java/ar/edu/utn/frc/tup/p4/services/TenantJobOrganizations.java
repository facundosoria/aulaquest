package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/** Resolves persisted organizations for scheduled work without a platform or TUP default. */
@Service
@RequiredArgsConstructor
public class TenantJobOrganizations {

    /** Contenidos persistidos, de donde salen las organizaciones. */
    private final ContentRepository contents;

    /**
     * Returns the organizations represented by persisted content, including logically deleted rows.
     * @return organization ids in stable order
     */
    public List<UUID> findAll() {
        return contents.findDistinctOrganizationIds();
    }
}
