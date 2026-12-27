package androidx.activity.result;
public abstract class ActivityResultLauncher<I> {
    public abstract void launch(I input);
    /** The result the launched activity gives back. */
    public abstract void answer(Object result);
}
