package app.folderenhancer.android;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.core.ObservableEmitter;
import java.util.concurrent.CopyOnWriteArrayList;

public final class LibraryRefresh {
    private static final Object CHANGED = new Object();
    private static final CopyOnWriteArrayList<ObservableEmitter<Object>> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Observable<Object> CHANGES = Observable.create(emitter -> {
        ObservableEmitter<Object> serialized = emitter.serialize();
        LISTENERS.add(serialized);
        emitter.setCancellable(() -> LISTENERS.remove(serialized));
    });

    private LibraryRefresh() {}

    public static <T> Observable<T> rebindOnCoverUpdate(Observable<T> snapshots) {
        // Share the stock subscription. A cover change reuses its last snapshot until it terminates.
        return snapshots.publish(shared -> {
            // Errors reach the original branch only, so RxJava cannot deliver the same failure twice.
            Observable<T> completion = shared.filter(snapshot -> false)
                    .onErrorResumeNext(failure -> Observable.never());
            return Observable.combineLatest(CHANGES.startWithItem(CHANGED), shared, (change, snapshot) -> snapshot)
                    .takeUntil(completion);
        });
    }

    static void coversChanged() {
        for (ObservableEmitter<Object> listener : LISTENERS) listener.onNext(CHANGED);
    }
}
