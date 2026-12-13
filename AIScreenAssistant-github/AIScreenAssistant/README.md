# AI Screen Solver (Android)

Ứng dụng trợ lý AI cửa sổ nổi trên Android: hỗ trợ nhập API Key tùy chọn (**Gemini**, **ChatGPT/OpenAI**, hoặc **Custom Endpoint**), chụp màn hình khi bấm nút nổi, phân tích câu hỏi/hình ảnh và tự động chạm chọn đáp án.

## Tự động build file `.apk` bằng GitHub Actions

Repository này đã tích hợp sẵn `.github/workflows/build-apk.yml`.
1. Sau khi đẩy toàn bộ mã nguồn lên GitHub, vào tab **Actions** trên repository.
2. Chọn workflow **Build Android APK** (tự động chạy khi push lên nhánh `main`/`master` hoặc bấm **Run workflow**).
3. Chờ khoảng 2–3 phút để GitHub biên dịch xong, kéo xuống mục **Artifacts** và tải **AIScreenSolver-APK** về để lấy file `app-debug.apk` cài lên điện thoại.
