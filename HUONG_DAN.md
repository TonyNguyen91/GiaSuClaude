# Gia sư Claude: hướng dẫn build và dùng

## 1. Chuẩn bị
1. Tạo API key tại https://console.anthropic.com (mục API Keys) và nạp ít tiền (Billing).
2. Cài **Android Studio** (bản mới nhất) trên máy Windows.
3. Trên điện thoại: bật **Tùy chọn nhà phát triển → Gỡ lỗi USB** (vào Giới thiệu điện thoại, chạm 7 lần vào "Số hiệu bản dựng").

## 2. Build và cài
1. Giải nén `GiaSuClaude.zip` → Android Studio → **Open** → chọn thư mục `GiaSuClaude`.
2. Đợi Gradle sync (lần đầu 5–15 phút, cần mạng). Nếu Android Studio gợi ý nâng cấp AGP/Gradle thì cứ đồng ý.
3. Cắm điện thoại bằng cáp USB → chọn máy ở thanh trên cùng → bấm nút ▶ **Run**.
   - Hoặc: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**, file nằm ở `app/build/outputs/apk/debug/app-debug.apk`, chép sang điện thoại để cài.

## 3. Lần đầu mở app
1. Cho phép **Camera** và **Micro**.
2. Màn hình Cài đặt hiện ra: dán API key, nhập tên con, chọn mô hình (Haiku là đủ), bấm Lưu.
3. Kiểm tra điện thoại đã có **giọng đọc tiếng Việt**: Cài đặt → Hỗ trợ tiếp cận / Quản lý chung → Chuyển văn bản thành giọng nói → Công cụ Google → tải gói Tiếng Việt.
4. Nhận giọng nói cần app **Google** trên máy. Có thể tải gói nhận dạng tiếng Việt ngoại tuyến để nhanh hơn.

## 4. Dùng hằng ngày
1. Kẹp điện thoại lên giá, camera sau chĩa xuống vở, cao khoảng 35–45 cm, **cắm sạc**.
2. Mở app → nhìn khung camera chỉnh cho thấy trọn trang vở → bấm **Bắt đầu**.
3. Bấm **Màn hình đen** để tiết kiệm pin. Chạm 2 lần vào màn hình (hoặc vuốt cạnh rồi bấm Quay lại) để thoát chế độ này.
4. **Không bấm nút nguồn.** Tắt màn hình thật thì Android sẽ dừng mic và camera, app tự dừng buổi học.
5. Xong buổi học thì bấm **Dừng**.

## 5. App hoạt động thế nào
- Mic nghe liên tục và miễn phí (bộ nhận giọng nói của Android). Mỗi câu nghe được sẽ gửi lên Claude.
- Claude **tự quyết định im lặng** nếu câu đó không dành cho nó (con tự đọc bài, nói với người khác, tiếng TV...).
- Khi câu hỏi liên quan đến vở, Claude tự gọi lệnh chụp ảnh, nói "Để Claude xem vở nhé", rồi trả lời.
- Lúc Claude đang nghĩ/nói thì app tạm không nghe (để khỏi tự nghe giọng mình). Con đợi Claude nói xong rồi hãy nói tiếp.
- Claude gợi ý từng bước, **không giải hộ bài**. Muốn chỉnh cách dạy thì ghi vào ô "Ghi chú thêm cho Claude".

## 6. Tiếng "bíp" và âm lượng
- Nhiều máy kêu "bíp" mỗi lần bắt đầu nghe. Khi tick "Tắt tiếng bíp", app tắt tiếng luồng Nhạc/Hệ thống/Thông báo trong lúc học, và giọng Claude phát qua **âm lượng Báo thức**. Hãy chỉnh âm lượng báo thức vừa nghe.
- Bấm Dừng thì âm lượng nhạc được bật lại.

## 7. Chi phí
- Chỉ tốn tiền khi gửi câu lên Claude và khi chụp ảnh. Câu nào Claude im lặng vẫn tính một lượt nhỏ.
- App chỉ giữ ảnh mới nhất trong lịch sử, và chỉ giữ khoảng 24 lượt hội thoại gần nhất.
- Xem chi phí thực tế ở console.anthropic.com → Usage. Nên đặt **giới hạn chi tiêu hằng tháng** ở đó.

## 8. Lưu ý
- API key lưu trong máy. App này chỉ nên dùng trong gia đình, đừng gửi file APK cho người khác.
- Lời nói và ảnh vở được gửi tới Anthropic để xử lý. Bố mẹ nên giám sát khi con dùng.

## 9. Sửa lỗi thường gặp
| Hiện tượng | Cách xử lý |
|---|---|
| "Lỗi API 401" | API key sai, vào Cài đặt dán lại |
| "Lỗi API 400 … model" | Tên mô hình không còn dùng được: sửa `MODEL_FAST`/`MODEL_SMART` trong `Prefs.kt` |
| Không nghe được gì | Kiểm tra quyền Micro, đã cài app Google, có mạng |
| Đọc bằng giọng tiếng Anh | Chưa tải giọng đọc tiếng Việt (mục 3.3) |
| App tự dừng | Có ai bấm nút nguồn; hoặc tắt "Tối ưu pin" cho app trong Cài đặt |
| Ảnh tối, Claude không đọc được | Bật đèn bàn, chỉnh giá cho camera vuông góc với vở |

## Cấu trúc mã nguồn
- `MainActivity.kt`: giao diện, màn hình đen, cài đặt
- `TutorSession.kt`: vòng lặp nghe, hỏi Claude, chụp ảnh, nói; **lời dặn cho Claude (system prompt)** nằm ở hàm `systemPrompt()`
- `ClaudeClient.kt`: gọi Claude API
- `SpeechListener.kt`: nghe liên tục
- `Speaker.kt`: đọc to
- `CameraHelper.kt`: camera, chụp và thu nhỏ ảnh
