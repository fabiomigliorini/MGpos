package br.com.mgpapelaria.mgpos;

import android.graphics.Bitmap;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/**
 * A impressora do Gertec TSG810 (Feitian F100 por dentro), falando direto com o serviço
 * com.ftpos.apiservice. Os códigos de cada chamada foram lidos no APK do próprio aparelho
 * (IServiceManagerF100 e IPrinterF100), porque a interface não tem documentação pública.
 */
public class FtPrinter {
    public static final String PACOTE = "com.ftpos.apiservice";
    public static final String ACAO = "com.pos.aidl.remote.service";

    private static final String SM = "com.ftpos.apiservice.aidl.IServiceManagerF100";
    private static final String PR = "com.ftpos.apiservice.aidl.printer.IPrinterF100";
    private static final String LS = "com.ftpos.apiservice.aidl.printer.IOnPrinterListenerF100";

    public static final int ALINHA_ESQUERDA = 1;
    public static final int ALINHA_CENTRO = 2;
    public static final int ALINHA_DIREITA = 4;

    public interface Retorno {
        void ok();

        void erro(int codigo);
    }

    public static class Status {
        public int retorno;
        public Boolean papel;
        public int temperatura;
        public int outro;

        @Override
        public String toString() {
            return "retorno=" + retorno + " papel=" + papel + " temperatura=" + temperatura + " outro=" + outro;
        }
    }

    private final IBinder impressora;

    private FtPrinter(IBinder impressora) {
        this.impressora = impressora;
    }

    /** A impressora a partir do binder do serviço (código 3 do IServiceManagerF100). */
    public static FtPrinter doServico(IBinder servico) throws RemoteException {
        Parcel d = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SM);
            servico.transact(3, d, r, 0);
            r.readException();
            IBinder b = r.readStrongBinder();
            if (b == null) throw new RemoteException("o serviço não devolveu a impressora");
            return new FtPrinter(b);
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    public static String versao(IBinder servico) throws RemoteException {
        Parcel d = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            d.writeInterfaceToken(SM);
            servico.transact(1, d, r, 0);
            r.readException();
            return r.readString();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    private interface Args {
        void escreve(Parcel d);
    }

    private int chamaInt(int codigo, Args args) throws RemoteException {
        Parcel d = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            d.writeInterfaceToken(PR);
            if (args != null) args.escreve(d);
            impressora.transact(codigo, d, r, 0);
            r.readException();
            return r.readInt();
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    public int abrir() throws RemoteException {
        return chamaInt(1, null);
    }

    public int fechar() throws RemoteException {
        return chamaInt(2, null);
    }

    /** Começa uma página nova: 384 pontos de largura, em branco. */
    public int novaPagina() throws RemoteException {
        return chamaInt(3, null);
    }

    public int escuridao(int nivel) throws RemoteException {
        return chamaInt(4, d -> d.writeInt(nivel));
    }

    public int alinhar(int alinhamento) throws RemoteException {
        return chamaInt(8, d -> d.writeInt(alinhamento));
    }

    /** Desenha a imagem na página (até 384 pontos de largura; maior, o serviço reduz). */
    public int imagem(Bitmap bitmap) throws RemoteException {
        return chamaInt(10, d -> {
            d.writeInt(1);
            bitmap.writeToParcel(d, 0);
        });
    }

    public int avancar(int linhas) throws RemoteException {
        return chamaInt(14, d -> d.writeInt(linhas));
    }

    public Status status() throws RemoteException {
        Parcel d = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            d.writeInterfaceToken(PR);
            impressora.transact(15, d, r, 0);
            r.readException();
            Status s = new Status();
            s.retorno = r.readInt();
            if (r.readInt() != 0) {
                s.papel = (Boolean) r.readValue(Boolean.class.getClassLoader());
                s.temperatura = r.readInt();
                s.outro = r.readInt();
            }
            return s;
        } finally {
            d.recycle();
            r.recycle();
        }
    }

    /** Manda a página para o papel; o serviço avisa no fim pelo retorno. */
    public void imprimir(Retorno retorno) throws RemoteException {
        Binder ouvinte = new Binder() {
            @Override
            protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) {
                if (code == INTERFACE_TRANSACTION) {
                    reply.writeString(LS);
                    return true;
                }
                data.enforceInterface(LS);
                if (code == 1) {
                    retorno.ok();
                } else if (code == 2) {
                    retorno.erro(data.readInt());
                } else {
                    return false;
                }
                if (reply != null) reply.writeNoException();
                return true;
            }
        };
        ouvinte.attachInterface(null, LS);
        Parcel d = Parcel.obtain();
        Parcel r = Parcel.obtain();
        try {
            d.writeInterfaceToken(PR);
            d.writeStrongBinder(ouvinte);
            impressora.transact(13, d, r, 0);
            r.readException();
        } finally {
            d.recycle();
            r.recycle();
        }
    }
}
