package app.folderenhancer.android;

import io.reactivex.rxjava3.core.Observable;
import io.reactivex.rxjava3.observers.TestObserver;
import io.reactivex.rxjava3.plugins.RxJavaPlugins;
import io.reactivex.rxjava3.subjects.PublishSubject;
import java.util.concurrent.atomic.AtomicInteger;

public final class LibraryRefreshTest {
    public static void main(String[] args) {
        PublishSubject<String> stock = PublishSubject.create();
        AtomicInteger subscriptions = new AtomicInteger();
        TestObserver<String> display = LibraryRefresh.rebindOnCoverUpdate(
                stock.doOnSubscribe(ignored -> subscriptions.incrementAndGet())).test();
        LibraryRefresh.coversChanged();
        display.assertNoValues();
        stock.onNext("first folder set");
        LibraryRefresh.coversChanged();
        stock.onNext("fresh folder set");
        LibraryRefresh.coversChanged();
        display.assertValues("first folder set", "first folder set", "fresh folder set", "fresh folder set");
        if (subscriptions.get() != 1) throw new AssertionError("A cover change resubscribed to Spotify.");
        stock.onComplete();
        LibraryRefresh.coversChanged();
        display.assertValueCount(4).assertComplete().assertNoErrors();

        LibraryRefresh.rebindOnCoverUpdate(Observable.just("first", "second"))
                .test().assertResult("first", "second");
        PublishSubject<String> failing = PublishSubject.create();
        TestObserver<String> failure = LibraryRefresh.rebindOnCoverUpdate(failing).test();
        IllegalStateException expected = new IllegalStateException("upstream failure");
        AtomicInteger undeliverable = new AtomicInteger();
        RxJavaPlugins.setErrorHandler(ignored -> undeliverable.incrementAndGet());
        try {
            failing.onError(expected);
        } finally {
            RxJavaPlugins.reset();
        }
        failure.assertError(expected).assertNoValues();
        if (undeliverable.get() != 0) throw new AssertionError("Upstream failure was delivered twice.");
        PublishSubject<String> disposed = PublishSubject.create();
        LibraryRefresh.rebindOnCoverUpdate(disposed).test().dispose();
        if (disposed.hasObservers()) throw new AssertionError("Disposed display still observes the library.");
        System.out.println("PASS: immediate replay, one subscription, completion, failure, and disposal.");
    }
}
