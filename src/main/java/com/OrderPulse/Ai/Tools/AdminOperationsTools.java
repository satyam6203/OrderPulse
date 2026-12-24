package com.OrderPulse.Ai.Tools;

import com.OrderPulse.Ai.DTO.AdminInsightsResponse;
import com.OrderPulse.Ai.Service.AiOperationsService;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class AdminOperationsTools {

    private final AiToolAuth toolAuth;
    private final AiOperationsService operationsService;

    public AdminOperationsTools(AiToolAuth toolAuth, @Lazy AiOperationsService operationsService) {
        this.toolAuth = toolAuth;
        this.operationsService = operationsService;
    }

    @Tool(name = "getOperationsSummary", description = "Fetch aggregated Tomato Live operational metrics (total orders, delayed orders, waiting for rider, average delivery time, high-demand areas). ADMIN only.")
    public Map<String, Object> getOperationsSummary(ToolContext toolContext) {
        toolAuth.requireAdmin(toolContext);
        AdminInsightsResponse insights = operationsService.computeInsights();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("totalOrders", insights.totalOrders());
        map.put("currentlyDelayedOrders", insights.currentlyDelayedOrders());
        map.put("waitingForRiderAssignment", insights.waitingForRiderAssignment());
        map.put("delayedAnalysesToday", insights.delayedAnalysesToday());
        map.put("mostCommonDelayReasonToday", insights.mostCommonDelayReasonToday());
        map.put("averageDeliveryMinutes", insights.averageDeliveryMinutes());
        map.put("delayReasonBreakdown", insights.delayReasonBreakdown());
        map.put("topDelayedRestaurants", insights.topDelayedRestaurants());
        map.put("highDemandAreas", insights.highDemandAreas());
        return map;
    }
}
