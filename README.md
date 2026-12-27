# SoraCoin v1.0.0

Plugin tiền tệ nạp chính thức cho máy chủ **SoraMC** (Leaf/Paper `26.2`, Java `25`), thay thế hoàn toàn **PlayerPoints** và chạy song song với **SoraNap v1.4.3**. Tích hợp Ví GUI 6 mục đối xứng không kính nền (tối ưu Java & Bedrock), Lịch Sử Nạp/Tiêu tách biệt theo giờ `UTC+7`, Bảng Top Coin & Top Đại Gia Nạp, Gói Nạp Mới và Gói Ưu Đãi.

## Hướng dẫn Build bằng Maven (Termux / Linux)

```bash
mvn clean package
```

File đầu ra nằm tại `target/SoraCoin-1.0.0.jar`. Copy vào thư mục `plugins/` của server `chill` và khởi động lại.

## Chuyển dữ liệu từ PlayerPoints

1. Cài `SoraCoin-1.0.0.jar` vào `plugins/` (giữ nguyên thư mục `plugins/PlayerPoints/playerpoints.db`).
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
