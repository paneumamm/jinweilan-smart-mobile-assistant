package com.jinweilan.trade.modules.portfolio_rebalance;

import com.jinweilan.trade.modules.order.Leg;
import java.util.*;
import java.math.*;
import static com.jinweilan.trade.common.Conflict.require;

public record Allocation(int account, BigDecimal cash, Map<String,BigDecimal> holdings,
                         Map<String,BigDecimal> weights) {
    public boolean matches() {
        return holdings.keySet().equals(weights.keySet());
    }

    public Map<String,BigDecimal> targetAmounts() {
        BigDecimal total = holdings.values().stream().reduce(cash,BigDecimal::add);
        require(weights.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add)
                .compareTo(BigDecimal.ONE)==0, "组合权重合计必须为 1");
        Map<String,BigDecimal> amounts = new TreeMap<>();
        BigDecimal residue = total;
        var codes = new TreeSet<>(weights.keySet());
        for (String code : codes) {
            BigDecimal target = code.equals(codes.last()) ? residue :
                    total.multiply(weights.get(code)).setScale(2,RoundingMode.DOWN);
            residue = residue.subtract(target);
            amounts.put(code, target);
        }
        return amounts;
    }

    public List<Leg> trades() {
        Map<String,BigDecimal> delta = new TreeMap<>();
        holdings.forEach((code,value) -> delta.put(code,value.negate()));
        targetAmounts().forEach((code,target) -> delta.merge(code,target,BigDecimal::add));
        delta.put("", cash.negate());
        List<Leg> legs = new ArrayList<>();
        for (var dest : delta.entrySet()) {
            if (dest.getValue().signum()<=0) continue;
            for (var src : delta.entrySet()) {
                if (src.getValue().signum()>=0) continue;
                BigDecimal amount = src.getValue().negate().min(dest.getValue());
                legs.add(new Leg(src.getKey().isEmpty()?null:src.getKey(),dest.getKey(),amount));
                src.setValue(src.getValue().add(amount));
                dest.setValue(dest.getValue().subtract(amount));
                if (dest.getValue().signum()==0) break;
            }
        }
        return legs;
    }
}
