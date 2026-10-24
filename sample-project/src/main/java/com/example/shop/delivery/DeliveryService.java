package com.example.shop.delivery;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class DeliveryService {
    private final DeliveryMapper deliveryMapper;

    public DeliveryService(DeliveryMapper deliveryMapper) {
        this.deliveryMapper = deliveryMapper;
    }

    public List<Delivery> list(String status) {
        return deliveryMapper.selectDeliveries(status);
    }

    public Delivery byOrder(Long orderId) {
        return deliveryMapper.selectByOrder(orderId);
    }

    public void changeStatus(Long deliveryId, DeliveryStatus status) {
        deliveryMapper.updateStatus(deliveryId, status.name());
    }
}
