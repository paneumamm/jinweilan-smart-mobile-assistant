package com.jinweilan.trade.modules.order.service.impl;

import com.jinweilan.trade.common.response.PageResult;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.mapper.TradeOrderQueryMapper;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderListVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderLogVO;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
public class TradeOrderQueryServiceImpl implements TradeOrderQueryService {
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_SIZE = 20;
    private static final int MAX_SIZE = 100;
    private final TradeOrderQueryMapper queryMapper;

    public TradeOrderQueryServiceImpl(TradeOrderQueryMapper queryMapper) {
        this.queryMapper = queryMapper;
    }

    @Override
    public TradeOrderDetailVO getOrderById(Long orderId) {
        if (orderId == null || orderId <= 0) {
            throw bad("交易单 ID 必须为正整数");
        }
        TradeOrderDetailVO detail = queryMapper.selectDetailById(orderId);
        if (detail == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "交易单不存在: " + orderId);
        }
        detail.setItems(queryMapper.selectItems(orderId));
        return detail;
    }

    @Override
    public TradeOrderDetailVO getOrderByNo(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) {
            throw bad("交易单编号不能为空");
        }
        String normalized = orderNo.trim();
        if (normalized.length() > 32) {
            throw bad("交易单编号长度不能超过 32");
        }
        TradeOrderDetailVO detail = queryMapper.selectDetailByNo(normalized);
        if (detail == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "交易单不存在: " + normalized);
        }
        detail.setItems(queryMapper.selectItems(detail.getId()));
        return detail;
    }

    @Override
    public PageResult<TradeOrderListVO> queryOrders(TradeOrderQueryRequest request) {
        TradeOrderQueryRequest q = request == null ? new TradeOrderQueryRequest() : request;
        int page = q.getPage() == null ? DEFAULT_PAGE : q.getPage();
        int size = q.getSize() == null ? DEFAULT_SIZE : q.getSize();
        if (page < 1) {
            throw bad("页码必须大于等于 1");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw bad("每页条数必须在 1 到 " + MAX_SIZE + " 之间");
        }
        if (q.getAccountId() != null && q.getAccountId() <= 0) {
            throw bad("财富账户编号必须为正整数");
        }
        if (q.getPortfolioId() != null && q.getPortfolioId() <= 0) {
            throw bad("组合编号必须为正整数");
        }
        if (q.getOrderNo() != null) {
            String orderNo = q.getOrderNo().trim();
            if (orderNo.length() > 32) {
                throw bad("交易单编号长度不能超过 32");
            }
            q.setOrderNo(orderNo);
        }
        if (q.getSourceId() != null) {
            String sourceId = q.getSourceId().trim();
            if (sourceId.length() > 64) {
                throw bad("来源标识长度不能超过 64");
            }
            q.setSourceId(sourceId);
        }
        if (q.getCreatedFrom() != null && q.getCreatedTo() != null
                && q.getCreatedFrom().isAfter(q.getCreatedTo())) {
            throw bad("创建时间起始不能晚于结束时间");
        }
        q.setPage(page);
        q.setSize(size);
        long total = queryMapper.count(q);
        long offset = (long) (page - 1) * size;
        if (total == 0 || offset >= total) {
            return new PageResult<>(List.of(), page, size, total);
        }
        List<TradeOrderListVO> items = queryMapper.selectPage(q, offset, size);
        return new PageResult<>(items, page, size, total);
    }

    @Override
    public PageResult<TradeOrderLogVO> queryOrderLogs(Long orderId, Integer pageInput, Integer sizeInput) {
        if (orderId == null || orderId <= 0) {
            throw bad("交易单 ID 必须为正整数");
        }
        int page = pageInput == null ? DEFAULT_PAGE : pageInput;
        int size = sizeInput == null ? DEFAULT_SIZE : sizeInput;
        if (page < 1) {
            throw bad("页码必须大于等于 1");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw bad("每页条数必须在 1 到 " + MAX_SIZE + " 之间");
        }
        if (queryMapper.selectOrderNoById(orderId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "交易单不存在: " + orderId);
        }
        long total = queryMapper.countLogs(orderId);
        long offset = (long) (page - 1) * size;
        if (total == 0 || offset >= total) {
            return new PageResult<>(List.of(), page, size, total);
        }
        return new PageResult<>(queryMapper.selectLogs(orderId, offset, size), page, size, total);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
