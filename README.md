# SoraCoin v1.0.0

Plugin tiền tệ nạp chính thức cho máy chủ **SoraMC** (Leaf/Paper `26.2`, Java `25`), thay thế hoàn toàn **PlayerPoints** với hệ thống Ví GUI không kính nền (tối ưu Java & Bedrock), Lịch Sử Nạp/Tiêu tách biệt, Bảng Top Coin & Top Đại Gia Nạp, Gói Nạp Mới, Gói Ưu Đãi và hệ thống **Code Nạp 1 lượt** (tùy chọn không HSD hoặc có HSD theo giờ `UTC+7`).

## Hướng dẫn Build bằng Maven (Termux / Linux)

```bash
mvn clean package
```

File đầu ra nằm tại `target/SoraCoin-1.0.0.jar`. Copy vào thư mục `plugins/` của server `chill` và khởi động lại.

## Chuyển dữ liệu từ PlayerPoints

1. Cài `SoraCoin-1.0.0.jar` vào `plugins/` (có thể giữ thư mục `plugins/PlayerPoints/playerpoints.db`).
2. Chạy lệnh trên console:
   ```text
   coin admin migrate playerpoints
   ```
3. Kiểm tra số dư đã chuyển đủ, sau đó gỡ file `.jar` của PlayerPoints.

## Kết nối với SoraNap

Trong `config.yml` của **SoraNap**, đổi lệnh cộng coin từ `p give %player% %coin%` thành:

```text
coin give %player% %coin% --deposit --reason "Nạp ngày {date} ({time})"
```

Xem chi tiết toàn bộ lệnh, phân quyền LuckPerms và PlaceholderAPI tại `WIKI.md`.
