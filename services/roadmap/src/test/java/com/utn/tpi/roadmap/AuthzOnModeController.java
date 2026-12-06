package com.utn.tpi.roadmap;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Minimal endpoints protected by the starter aspect for the ON-mode test. */
@RestController
public class AuthzOnModeController {

    /** Graph read fixture. */
    @GetMapping("/test/graph")
    @RequirePermission(value = "roadmap.graph.read",
            legacyRoles = {Roles.ADMIN, Roles.STUDENT})
    public String graph() {
        return "ok";
    }

    /** Maintenance write fixture. */
    @GetMapping("/test/maintenance")
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {Roles.ADMIN})
    public String maintenance() {
        return "ok";
    }
}
