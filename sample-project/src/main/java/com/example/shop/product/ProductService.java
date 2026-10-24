package com.example.shop.product;

import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ProductService {
    private final ProductMapper productMapper;

    public ProductService(ProductMapper productMapper) {
        this.productMapper = productMapper;
    }

    public List<Product> list(String category) {
        return productMapper.selectProducts(category);
    }

    public Product get(Long productId) {
        return productMapper.selectProduct(productId);
    }

    public void save(Product product) {
        if (product.getProductId() == null) {
            productMapper.insertProduct(product);
        } else {
            productMapper.updateProduct(product);
        }
    }
}
