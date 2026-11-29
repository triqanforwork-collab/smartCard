package gym.desktop;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Quản lý khe cắm đầu đọc thẻ ảo (chế độ đa thẻ): tại một thời điểm chỉ có tối đa 1 thẻ đang cắm (Cách 1).
 */
public class VirtualCardManager {
    private final Database db;
    private VirtualCard inserted;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public VirtualCardManager(Database db) {
        this.db = db;
    }

    public Database db() {
        return db;
    }

    public synchronized VirtualCard inserted() {
        return inserted;
    }

    public synchronized boolean hasCard() {
        return inserted != null;
    }

    /** Cắm thẻ vào khe đọc; nếu khe đang có thẻ thì báo lỗi (Cách 1). */
    public synchronized void insert(VirtualCard card) {
        if (card == null) return;
        if (inserted != null) {
            throw new IllegalStateException("Đầu đọc đang bận! Thẻ \"" + inserted.label
                    + "\" chưa được rút ra. Vui lòng rút thẻ hiện tại trước khi cắm thẻ mới.");
        }
        card.deselect();
        this.inserted = card;
        notifyListeners();
    }

    /** Rút thẻ khỏi khe đọc và xóa trạng thái đăng nhập (PIN/RAM). */
    public synchronized void eject() {
        if (inserted != null) {
            inserted.deselect();
            inserted = null;
            notifyListeners();
        }
    }

    public void notifyListeners() {
        for (Runnable r : listeners) {
            try {
                r.run();
            } catch (Exception ignored) {
            }
        }
    }

    public void addListener(Runnable r) {
        listeners.add(r);
    }
}
