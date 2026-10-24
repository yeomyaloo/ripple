package com.example.shop.code;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface CommonCodeMapper {
    List<CommonCode> selectByGroup(@Param("groupCode") String groupCode);
}
