package com.fk.next.server.im;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;

/**
 * 企业微信回调加解密(官方协议实现,M3-A 平台适配层):
 *   签名 = sha1(sort(token, timestamp, nonce, encrypt) 拼接);
 *   AESKey = base64decode(encodingAESKey + "=")(32B),IV = AESKey 前 16B;
 *   明文 = 16B 随机 + 4B msg 长度(网络序) + msg + receiveid(corpid),PKCS7 填充,CBC 模式。
 * 被动回复同协议加密回包。参考:企业微信「回调消息加解密方案」公开协议文档。
 */
public final class WecomCrypto {

    private final byte[] aesKey;
    private final String token;
    private final String corpId;

    public WecomCrypto(String token, String encodingAesKey, String corpId) {
        this.token = token;
        this.corpId = corpId;
        this.aesKey = Base64.getDecoder().decode(encodingAesKey + "=");
    }

    public String signature(String timestamp, String nonce, String encrypt) {
        String[] arr = {token, timestamp, nonce, encrypt};
        Arrays.sort(arr);
        StringBuilder sb = new StringBuilder();
        for (String s : arr) sb.append(s);
        return sha1(sb.toString());
    }

    public boolean verify(String msgSignature, String timestamp, String nonce, String encrypt) {
        return signature(timestamp, nonce, encrypt).equals(msgSignature);
    }

    public String decrypt(String base64Encrypt) {
        try {
            byte[] enc = Base64.getDecoder().decode(base64Encrypt);
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(aesKey, 0, 16));
            byte[] plain = cipher.doFinal(enc);
            // 去 PKCS7 填充
            int pad = plain[plain.length - 1];
            byte[] body = Arrays.copyOfRange(plain, 16, plain.length - pad);
            int len = ((body[0] & 0xff) << 24) | ((body[1] & 0xff) << 16) | ((body[2] & 0xff) << 8) | (body[3] & 0xff);
            String msg = new String(Arrays.copyOfRange(body, 4, 4 + len), StandardCharsets.UTF_8);
            String fromCorp = new String(Arrays.copyOfRange(body, 4 + len, body.length), StandardCharsets.UTF_8);
            if (!corpId.equals(fromCorp)) throw new IllegalStateException("corpId mismatch: " + fromCorp);
            return msg;
        } catch (Exception e) {
            throw new IllegalStateException("wecom decrypt failed: " + e.getMessage(), e);
        }
    }

    public String encrypt(String plainMsg) {
        try {
            byte[] random = new byte[16];
            new Random().nextBytes(random);
            byte[] msg = plainMsg.getBytes(StandardCharsets.UTF_8);
            byte[] corp = corpId.getBytes(StandardCharsets.UTF_8);
            byte[] len = new byte[]{(byte) (msg.length >> 24), (byte) (msg.length >> 16),
                    (byte) (msg.length >> 8), (byte) msg.length};
            byte[] raw = concat(random, len, msg, corp);
            // PKCS7
            int pad = 32 - (raw.length % 32);
            byte[] padded = Arrays.copyOf(raw, raw.length + pad);
            Arrays.fill(padded, raw.length, padded.length, (byte) pad);
            Cipher cipher = Cipher.getInstance("AES/CBC/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), new IvParameterSpec(aesKey, 0, 16));
            return Base64.getEncoder().encodeToString(cipher.doFinal(padded));
        } catch (Exception e) {
            throw new IllegalStateException("wecom encrypt failed: " + e.getMessage(), e);
        }
    }

    /** 被动回复回包 XML(加密 + 签名) */
    public String replyXml(String replyMsgXml) {
        String encrypt = encrypt(replyMsgXml);
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String nonce = String.valueOf(Math.abs(new Random().nextLong()));
        String sig = signature(timestamp, nonce, encrypt);
        return "<xml>\n<Encrypt><![CDATA[" + encrypt + "]]></Encrypt>\n"
                + "<MsgSignature><![CDATA[" + sig + "]]></MsgSignature>\n"
                + "<TimeStamp>" + timestamp + "</TimeStamp>\n"
                + "<Nonce><![CDATA[" + nonce + "]]></Nonce>\n</xml>";
    }

    private static byte[] concat(byte[]... arrays) {
        int n = 0;
        for (byte[] a : arrays) n += a.length;
        byte[] out = new byte[n];
        int p = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, out, p, a.length);
            p += a.length;
        }
        return out;
    }

    static String sha1(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** 极简 XML 字段提取(企微固定报文形态;CDATA 感知) */
    public static String xmlField(String xml, String field) {
        int i = xml.indexOf("<" + field + ">");
        if (i < 0) return "";
        i += field.length() + 2;
        int j = xml.indexOf("</" + field + ">", i);
        if (j < 0) return "";
        String v = xml.substring(i, j);
        if (v.startsWith("<![CDATA[") && v.endsWith("]]>")) v = v.substring(9, v.length() - 3);
        return v;
    }
}
