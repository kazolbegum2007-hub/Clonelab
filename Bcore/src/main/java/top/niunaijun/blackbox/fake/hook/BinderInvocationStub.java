package top.niunaijun.blackbox.fake.hook;

import android.os.IBinder;
import android.os.IInterface;
import android.os.Parcel;
import android.os.RemoteException;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.FileDescriptor;
import java.util.Map;

import black.android.os.BRServiceManager;

/**
 * Created by Milk on 3/30/21.
 * * ∧＿∧
 * (`･ω･∥
 * 丶　つ０
 * しーＪ
 * 此处无Bug
 */
public abstract class BinderInvocationStub extends ClassInvocationStub implements IBinder {
    private IBinder mBaseBinder;

    public BinderInvocationStub(IBinder baseBinder) {
        mBaseBinder = baseBinder;
    }

    @Override
    protected void onBindMethod() {
    }

    @Nullable
    @Override
    public String getInterfaceDescriptor() throws RemoteException {
        // Patch 165: absent-service proxies are constructed
        // with a null base binder; answer like a dead binder
        // instead of NPE-ing the caller.
        return mBaseBinder == null ? null
                : mBaseBinder.getInterfaceDescriptor();
    }

    @Override
    public boolean pingBinder() {
        return mBaseBinder != null && mBaseBinder.pingBinder();
    }

    @Override
    public boolean isBinderAlive() {
        return mBaseBinder != null && mBaseBinder.isBinderAlive();
    }

    @Nullable
    @Override
    public IInterface queryLocalInterface(@NonNull String descriptor) {
        // Patch 165: Android contract is null on descriptor
        // mismatch. Returning the proxy for any descriptor
        // made asInterface() hand back a wrong-interface
        // object (ClassCastException downstream).
        try {
            String mine = getInterfaceDescriptor();
            if (descriptor == null || mine == null
                    || !descriptor.equals(mine)) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        }
        return (IInterface) getProxyInvocation();
    }

    @Override
    public void dump(@NonNull FileDescriptor fd, @Nullable String[] args) throws RemoteException {
        // Patch 148 audit: service dump prints real state.
        Patch136Marker.mark("binder.dump.blocked", "FAKE",
                getClass().getSimpleName());
    }

    @Override
    public void dumpAsync(@NonNull FileDescriptor fd, @Nullable String[] args) throws RemoteException {
        Patch136Marker.mark("binder.dumpAsync.blocked", "FAKE",
                getClass().getSimpleName());
    }

    @Override
    public boolean transact(int code, @NonNull Parcel data, @Nullable Parcel reply, int flags) throws RemoteException {
        // Patch 148 audit: raw transact bypasses every method
        // hook. Guest code uses the interface proxy; refuse.
        Patch136Marker.mark("binder.transact.blocked", "FAKE",
                getClass().getSimpleName() + " code=" + code);
        return false;
    }

    @Override
    public void linkToDeath(@NonNull DeathRecipient recipient, int flags) throws RemoteException {
        if (mBaseBinder == null) {
            throw new android.os.DeadObjectException();
        }
        mBaseBinder.linkToDeath(recipient, flags);
    }

    @Override
    public boolean unlinkToDeath(@NonNull DeathRecipient recipient, int flags) {
        return mBaseBinder != null
                && mBaseBinder.unlinkToDeath(recipient, flags);
    }


    protected void replaceSystemService(String name) {
        Map<String, IBinder> services = BRServiceManager.get().sCache();
        services.put(name, this);
    }
}
