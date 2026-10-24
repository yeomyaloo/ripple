package com.example.shop.common;

public class PageRequest {
    public static final int DEFAULT_PAGE_SIZE = 20;

    private int page = 1;
    private int size = DEFAULT_PAGE_SIZE;

    public int getPage() { return page; }
    public void setPage(int page) { this.page = Math.max(1, page); }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public int getOffset() { return (page - 1) * size; }
}
