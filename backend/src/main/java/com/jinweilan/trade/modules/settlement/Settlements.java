package com.jinweilan.trade.modules.settlement;

import com.jinweilan.trade.common.PageResult;
import com.jinweilan.trade.common.Pages;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class Settlements {
    private final SettlementRepository repository;

    public Settlements(SettlementRepository repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public PageResult<SettlementView> list(SettlementFilter filter) {
        Pages.validate(filter.page(), filter.size());
        long total = repository.count(filter);
        List<SettlementView> items = total == 0 ? List.of() : repository.findViews(filter);
        return new PageResult<>(items, filter.page(), filter.size(), total);
    }

    @Transactional(readOnly = true)
    public SettlementView detail(long id) {
        return repository.findViewById(id).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "交割单不存在"));
    }
}
