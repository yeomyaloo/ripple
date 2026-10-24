package com.example.shop.code;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;

@Service
public class CommonCodeService {
    private final CommonCodeMapper commonCodeMapper;
    private final Map<String, List<CommonCode>> cache = new ConcurrentHashMap<>();

    public CommonCodeService(CommonCodeMapper commonCodeMapper) {
        this.commonCodeMapper = commonCodeMapper;
    }

    public List<CommonCode> codes(String groupCode) {
        return cache.computeIfAbsent(groupCode, commonCodeMapper::selectByGroup);
    }

    public void evict() {
        cache.clear();
    }
}
