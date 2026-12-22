package com.jinweilan.trade.modules.fund.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.jinweilan.trade.modules.fund.dto.FundQueryRequest;
import com.jinweilan.trade.modules.fund.entity.Fund;
import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import com.jinweilan.trade.modules.fund.mapper.FundMapper;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class FundQueryServiceImpl implements FundQueryService {
    private final FundMapper fundMapper;

    public FundQueryServiceImpl(FundMapper fundMapper) {
        this.fundMapper = fundMapper;
    }

    @Override
    public FundVO getByCode(String fundCode) {
        String code = normalizeRequired(fundCode, "基金代码不能为空");
        if (code.length() > 16) {
            throw bad("基金代码长度不能超过 16");
        }
        Fund fund = fundMapper.selectById(code);
        if (fund == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "基金不存在: " + code);
        }
        return toVO(fund);
    }

    @Override
    public List<FundVO> listByCodes(Collection<String> fundCodes) {
        if (fundCodes == null || fundCodes.isEmpty()) {
            return List.of();
        }
        Set<String> codes = new LinkedHashSet<>();
        for (String value : fundCodes) {
            if (value != null && !value.isBlank()) {
                codes.add(value.trim());
            }
        }
        if (codes.isEmpty()) {
            return List.of();
        }
        LambdaQueryWrapper<Fund> wrapper = Wrappers.lambdaQuery(Fund.class)
                .in(Fund::getCode, codes)
                .orderByAsc(Fund::getCode);
        return fundMapper.selectList(wrapper).stream().map(this::toVO).toList();
    }

    @Override
    public List<FundVO> listByType(String category) {
        FundQueryRequest request = new FundQueryRequest(null, category, null, null, null, null, null);
        return query(request);
    }

    @Override
    public List<FundVO> listActive() {
        return query(new FundQueryRequest(null, null, null, FundStatus.ACTIVE, null, null, null));
    }

    @Override
    public List<FundVO> listByNetValueDate(LocalDate netValueDate) {
        if (netValueDate == null) {
            throw bad("净值日期不能为空");
        }
        return query(new FundQueryRequest(null, null, null, null, null, null, netValueDate));
    }

    @Override
    public List<FundVO> query(FundQueryRequest request) {
        FundQueryRequest q = request == null
                ? new FundQueryRequest(null, null, null, null, null, null, null) : request;
        LambdaQueryWrapper<Fund> wrapper = Wrappers.lambdaQuery(Fund.class).orderByAsc(Fund::getCode);
        if (q.code() != null) {
            String code = q.code().trim();
            if (code.length() > 16) {
                throw bad("基金代码长度不能超过 16");
            }
            wrapper.eq(Fund::getCode, code);
        }
        if (q.category() != null) {
            wrapper.eq(Fund::getCategory, q.category().trim());
        }
        if (q.riskLevel() != null) {
            wrapper.eq(Fund::getRiskLevel, q.riskLevel());
        }
        if (q.status() != null) {
            wrapper.eq(Fund::getStatus, q.status());
        }
        if (q.subscriptionStatus() != null) {
            wrapper.eq(Fund::getSubscriptionStatus, q.subscriptionStatus());
        }
        if (q.redemptionStatus() != null) {
            wrapper.eq(Fund::getRedemptionStatus, q.redemptionStatus());
        }
        if (q.netValueDate() != null) {
            wrapper.eq(Fund::getNetValueDate, q.netValueDate());
        }
        List<FundVO> result = new ArrayList<>();
        for (Fund fund : fundMapper.selectList(wrapper)) {
            result.add(toVO(fund));
        }
        return result;
    }

    @Override
    public boolean isActive(String fundCode) {
        Fund fund = find(fundCode);
        return fund != null && fund.getStatus() == FundStatus.ACTIVE;
    }

    @Override
    public boolean canSubscribe(String fundCode) {
        Fund fund = find(fundCode);
        return fund != null && fund.getStatus() == FundStatus.ACTIVE
                && fund.getSubscriptionStatus() == FundTradeStatus.OPEN;
    }

    @Override
    public boolean canRedeem(String fundCode) {
        Fund fund = find(fundCode);
        return fund != null && fund.getStatus() == FundStatus.ACTIVE
                && fund.getRedemptionStatus() == FundTradeStatus.OPEN;
    }

    private Fund find(String fundCode) {
        if (fundCode == null || fundCode.isBlank()) {
            return null;
        }
        String code = fundCode.trim();
        return code.length() > 16 ? null : fundMapper.selectById(code);
    }

    private FundVO toVO(Fund f) {
        return new FundVO(f.getCode(), f.getName(), f.getCategory(), f.getRiskLevel(), f.getNetValue(),
                f.getNetValueDate(), f.getSubscriptionStatus(), f.getRedemptionStatus(), f.getStatus(),
                f.getCreatedAt(), f.getUpdatedAt());
    }

    private static String normalizeRequired(String value, String message) {
        if (value == null || value.isBlank()) {
            throw bad(message);
        }
        return value.trim();
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
