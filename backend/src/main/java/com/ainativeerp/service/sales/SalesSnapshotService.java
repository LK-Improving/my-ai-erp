package com.ainativeerp.service.sales;

import com.ainativeerp.exception.SalesSnapshotFailures;
import com.ainativeerp.mapper.sales.SalesSnapshotMapper;
import com.ainativeerp.model.sales.entity.SalesSnapshot;
import com.ainativeerp.security.SalesPilotAllowList;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Transactional;

@Configuration(proxyBeanMethods = false)
@Profile("sqlserver & sales-pilot")
class SalesSnapshotConfiguration {

    @Bean
    SalesSnapshotReader salesSnapshotReader(SalesSnapshotMapper mapper) {
        return new SalesSnapshotReader(mapper);
    }

    @Bean
    SalesSnapshotService salesSnapshotService(SalesPilotAllowList allowList, SalesSnapshotReader reader) {
        return new SalesSnapshotService(allowList, reader);
    }
}

public class SalesSnapshotService {

    private final SalesPilotAllowList allowList;
    private final SalesSnapshotReader reader;

    public SalesSnapshotService(SalesPilotAllowList allowList, SalesSnapshotReader reader) {
        this.allowList = allowList;
        this.reader = reader;
    }

    public SalesSnapshot readLatest(String username, String tenantId) {
        if (!allowList.permits(username, tenantId)) {
            throw new SalesSnapshotFailures.AccessDenied();
        }
        return reader.read();
    }
}

class SalesSnapshotReader {

    private final SalesSnapshotMapper mapper;

    SalesSnapshotReader(SalesSnapshotMapper mapper) {
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public SalesSnapshot read() {
        SalesSnapshot row = mapper.selectLatest();
        if (row == null) {
            throw new SalesSnapshotFailures.NotFound();
        }
        return row;
    }
}
