package com.jinweilan.trade.modules.correction;

import com.jinweilan.trade.common.PageResult;
import com.jinweilan.trade.common.Pages;
import com.jinweilan.trade.modules.settlement.SettlementFilter;
import com.jinweilan.trade.modules.settlement.SettlementOutcome;
import com.jinweilan.trade.modules.settlement.SettlementView;
import com.jinweilan.trade.modules.settlement.Settlements;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CorrectionQueries {
    private final CorrectionRepository repository;
    private final Settlements settlements;

    public CorrectionQueries(CorrectionRepository repository, Settlements settlements) {
        this.repository = repository;
        this.settlements = settlements;
    }

    @Transactional(readOnly = true)
    public PageResult<CorrectionView> list(Integer account, String status, int page, int size) {
        Pages.validate(page, size);
        long total = repository.count(account, status);
        List<CorrectionView> items = total == 0 ? List.of() : repository.findViews(account, status, page, size);
        return new PageResult<>(items, page, size, total);
    }

    @Transactional(readOnly = true)
    public CorrectionView detail(long settlementId) {
        return repository.findBySettlementId(settlementId).orElseThrow(
                () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "差错记录不存在"));
    }

    @Transactional(readOnly = true)
    public PageResult<SettlementView> failed(Integer account, String category, String state,
                                             int page, int size) {
        Pages.validate(page, size);
        Boolean retried = switch (state == null || state.isBlank() ? "ALL" : state) {
            case "ALL" -> null;
            case "UNRETRIED" -> false;
            case "RETRIED" -> true;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "重发状态无效");
        };
        return settlements.list(new SettlementFilter(account, SettlementOutcome.FAIL.name(),
                null, null, category, retried, page, size));
    }

    @Transactional(readOnly = true)
    public List<AlternativeFund> alternatives(long settlementId) {
        SettlementView view = settlements.detail(settlementId);
        if (view.outcome() != SettlementOutcome.FAIL) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "仅失败交割支持差错处理");
        }
        return repository.findAlternatives(view.category(), view.targetCode(), view.sourceCode());
    }
}
