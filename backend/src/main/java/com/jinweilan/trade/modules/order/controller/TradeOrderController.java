package com.jinweilan.trade.modules.order.controller;

import com.jinweilan.trade.common.response.ApiResponse;
import com.jinweilan.trade.common.response.PageResult;
import com.jinweilan.trade.modules.order.RebalanceResults;
import com.jinweilan.trade.modules.order.dto.CreateTradeOrderRequest;
import com.jinweilan.trade.modules.order.dto.TradeOrderQueryRequest;
import com.jinweilan.trade.modules.order.enums.OrderSourceType;
import com.jinweilan.trade.modules.order.service.TradeOrderCommandService;
import com.jinweilan.trade.modules.order.service.TradeOrderQueryService;
import com.jinweilan.trade.modules.order.vo.TradeOrderCreatedResult;
import com.jinweilan.trade.modules.order.vo.TradeOrderDetailVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderListVO;
import com.jinweilan.trade.modules.order.vo.TradeOrderLogVO;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Phase 2 交易单基础接口。既有 POST /api/orders/{id}/decision 仍由 TradeController 提供。
 * 创建仅生成 PENDING 申请；差错处理单的关联写入仍由 D 的 /api/corrections 编排。
 */
@RestController
@RequestMapping("/api/orders")
public class TradeOrderController {
    private final TradeOrderCommandService commandService;
    private final TradeOrderQueryService queryService;
    private final RebalanceResults results;

    public TradeOrderController(TradeOrderCommandService commandService, TradeOrderQueryService queryService,
                                RebalanceResults results) {
        this.results = results;
        this.commandService = commandService;
        this.queryService = queryService;
    }

    @PostMapping
    public ApiResponse<TradeOrderCreatedResult> create(@Valid @RequestBody CreateTradeOrderRequest input,
                                                        Principal principal) {
        if (input.sourceType() == OrderSourceType.CORRECTION) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "差错处理单请通过既有 POST /api/corrections 创建");
        }
        // 操作身份只取认证主体，忽略请求体中可能伪造的 createdBy。
        return ApiResponse.ok(commandService.createOrder(input.withCreatedBy(principal.getName())));
    }

    @GetMapping
    public ApiResponse<PageResult<TradeOrderListVO>> list(@Valid @ModelAttribute TradeOrderQueryRequest query) {
        return ApiResponse.ok(queryService.queryOrders(query));
    }

    @GetMapping("/{id}")
    public ApiResponse<TradeOrderDetailVO> detail(@PathVariable long id) {
        return ApiResponse.ok(queryService.getOrderById(id));
    }

    @GetMapping("/{id}/rebalance-result")
    public ApiResponse<RebalanceResults.Result> result(@PathVariable long id) {
        return ApiResponse.ok(results.get(id));
    }

    /** 订单详情操作历史：投顾/交易员只读，服务端按订单分页，不读取全量工作台日志。 */
    @GetMapping("/{id}/logs")
    public ApiResponse<PageResult<TradeOrderLogVO>> logs(@PathVariable long id,
                                                         @RequestParam(required = false) Integer page,
                                                         @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(queryService.queryOrderLogs(id, page, size));
    }
}
