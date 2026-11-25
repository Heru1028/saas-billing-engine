package com.saasbilling.tenant;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class TenantRlsAspect {

    @PersistenceContext
    private EntityManager entityManager;

    @Before("@annotation(org.springframework.transaction.annotation.Transactional) || within(@org.springframework.transaction.annotation.Transactional *)")
    public void applyRlsSettings() {
        if (TenantContext.isBypassRls()) {
            entityManager.createNativeQuery("SELECT set_config('app.bypass_rls', 'on', true)")
                    .getSingleResult();
            return;
        }
        UUID tenantId = TenantContext.getTenantId();
        if (tenantId != null) {
            entityManager.createNativeQuery("SELECT set_config('app.bypass_rls', 'off', true)")
                    .getSingleResult();
            entityManager.createNativeQuery("SELECT set_config('app.current_tenant_id', :tenantId, true)")
                    .setParameter("tenantId", tenantId.toString())
                    .getSingleResult();
        }
    }
}
