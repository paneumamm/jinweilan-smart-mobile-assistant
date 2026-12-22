package com.jinweilan.trade.modules.order.service;

import com.jinweilan.trade.modules.fund.enums.FundStatus;
import com.jinweilan.trade.modules.fund.enums.FundTradeStatus;
import com.jinweilan.trade.modules.fund.service.FundQueryService;
import com.jinweilan.trade.modules.fund.vo.FundVO;
import com.jinweilan.trade.modules.order.Leg;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * 基金交易限制的唯一校验口径：制单（公共命令、计划/账户调仓、差错重发）和执行前复核共用。
 * source 为空的明细是现金申购，只校验目标基金可申购；有 source 的转换还须校验来源基金可赎回。
 * 使用 FundQueryService 读取基金有效状态与申赎状态；只校验，不修改任何数据。
 */
@Component
public class FundTradeValidator {
    private final FundQueryService fundQueryService;

    public FundTradeValidator(FundQueryService fundQueryService) {
        this.fundQueryService = fundQueryService;
    }

    /**
     * 任一明细不合法即抛出 400/404/409 并使调用方事务回滚；成功时返回本次使用的基金快照，
     * 调用方可直接取其参考净值与净值日期写入明细，保证同一事务内只读取一次。
     */
    public Map<String, FundVO> requireTradable(List<Leg> legs) {
        if (legs == null || legs.isEmpty()) {
            throw bad("交易明细不能为空");
        }
        Set<String> codes = new LinkedHashSet<>();
        for (Leg leg : legs) {
            if (leg == null) {
                throw bad("交易明细不能为空");
            }
            String target = requireCode(leg.target(), "目标基金代码不能为空");
            codes.add(target);
            if (leg.source() != null) {
                codes.add(requireCode(leg.source(), "来源基金代码不能为空"));
            }
        }
        Map<String, FundVO> loaded = new LinkedHashMap<>();
        for (FundVO fund : fundQueryService.listByCodes(codes)) {
            loaded.put(fund.code(), fund);
        }
        for (String code : codes) {
            if (!loaded.containsKey(code)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "基金不存在: " + code);
            }
        }
        for (Leg leg : legs) {
            FundVO target = loaded.get(leg.target().trim());
            if (target.status() != FundStatus.ACTIVE) {
                throw conflict("基金已停用: " + target.code());
            }
            if (target.subscriptionStatus() != FundTradeStatus.OPEN) {
                throw conflict("基金当前不可申购: " + target.code() + " (" + target.subscriptionStatus() + ")");
            }
            if (leg.source() != null) {
                FundVO source = loaded.get(leg.source().trim());
                if (source.status() != FundStatus.ACTIVE) {
                    throw conflict("来源基金已停用: " + source.code());
                }
                if (source.redemptionStatus() != FundTradeStatus.OPEN) {
                    throw conflict("来源基金当前不可赎回: " + source.code() + " (" + source.redemptionStatus() + ")");
                }
            }
        }
        return loaded;
    }

    private static String requireCode(String code, String message) {
        if (code == null || code.isBlank()) {
            throw bad(message);
        }
        String normalized = code.trim();
        if (normalized.length() > 16) {
            throw bad("基金代码长度不能超过 16");
        }
        return normalized;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
