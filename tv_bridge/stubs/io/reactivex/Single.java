package io.reactivex;

import io.reactivex.disposables.Disposable;
import io.reactivex.functions.Consumer;

public abstract class Single<T> {
    public final Disposable subscribe(Consumer<? super T> consumer) {
        return null;
    }

    public final Disposable subscribe(Consumer<? super T> consumer, Consumer<? super Throwable> consumer2) {
        return null;
    }
}
