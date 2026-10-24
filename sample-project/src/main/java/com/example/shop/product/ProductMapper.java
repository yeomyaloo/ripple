package com.example.shop.product;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ProductMapper {
    List<Product> selectProducts(@Param("category") String category);

    Product selectProduct(@Param("productId") Long productId);

    int insertProduct(Product product);

    int updateProduct(Product product);

    int decreaseStock(@Param("productId") Long productId, @Param("quantity") int quantity);

    int increaseStock(@Param("productId") Long productId, @Param("quantity") int quantity);
}
