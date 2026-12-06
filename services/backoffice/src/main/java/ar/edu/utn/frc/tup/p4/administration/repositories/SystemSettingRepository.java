package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.SystemSetting;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data JPA repository of the system settings (HU19), keyed by setting key.
 */
@Repository
public interface SystemSettingRepository extends JpaRepository<SystemSetting, String> {

    /**
     * Lists every setting in key order (SYS-01 first).
     *
     * @return the settings, never null
     */
    List<SystemSetting> findAllByOrderBySettingKeyAsc();

    /**
     * Locks a catalog row while creating the first organization override.
     *
     * @param settingKey setting key to lock
     * @return the locked setting, if it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT setting FROM SystemSetting setting WHERE setting.settingKey = :settingKey")
    Optional<SystemSetting> findForUpdate(@Param("settingKey") String settingKey);
}
