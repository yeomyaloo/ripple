package com.example.shop.stat;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class StatService {
    private final StatMapper statMapper;

    public StatService(StatMapper statMapper) {
        this.statMapper = statMapper;
    }

    public List<GradeStat> gradeStats() {
        return statMapper.selectGradeStats();
    }

    public List<Map<String, Object>> dailySales() {
        return statMapper.selectDailySales();
    }
}
