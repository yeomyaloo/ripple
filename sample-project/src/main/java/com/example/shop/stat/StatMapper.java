package com.example.shop.stat;

import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface StatMapper {
    List<GradeStat> selectGradeStats();

    List<Map<String, Object>> selectDailySales();
}
