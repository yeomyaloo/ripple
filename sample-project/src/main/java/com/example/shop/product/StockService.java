package com.example.shop.product;

import com.example.shop.common.BusinessException;
import com.example.shop.order.OrderItem;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class StockService {
    private final ProductMapper productMapper;

    public StockService(ProductMapper productMapper) {
        this.productMapper = productMapper;
    }

    /** 주문 전 재고 확인. */
    public void checkStock(List<OrderItem> items) {
        for (OrderItem item : items) {
            Product product = productMapper.selectProduct(item.getProductId());
            if (product == null || !product.isOnSale()) {
                throw new BusinessException("PRODUCT_NOT_ON_SALE", "판매 중인 상품이 아닙니다.");
            }
            // 재고 수량과 주문 수량 비교 누락
        }
    }

    public void decrease(List<OrderItem> items) {
        for (OrderItem item : items) {
            productMapper.decreaseStock(item.getProductId(), item.getQuantity());
        }
    }

    public void restore(List<OrderItem> items) {
        for (OrderItem item : items) {
            productMapper.increaseStock(item.getProductId(), item.getQuantity());
        }
    }
}
