package android.net;

import android.os.Parcel;
import java.util.Collections;
import java.util.List;

public final class TestUri extends Uri {
    @Override
    public Builder buildUpon() {
        return null;
    }

    @Override
    public String getAuthority() {
        return "test";
    }

    @Override
    public String getEncodedAuthority() {
        return "test";
    }

    @Override
    public String getEncodedFragment() {
        return null;
    }

    @Override
    public String getEncodedPath() {
        return "/";
    }

    @Override
    public String getEncodedQuery() {
        return null;
    }

    @Override
    public String getEncodedSchemeSpecificPart() {
        return "//test/";
    }

    @Override
    public String getEncodedUserInfo() {
        return null;
    }

    @Override
    public String getFragment() {
        return null;
    }

    @Override
    public String getHost() {
        return "test";
    }

    @Override
    public String getLastPathSegment() {
        return null;
    }

    @Override
    public String getPath() {
        return "/";
    }

    @Override
    public List<String> getPathSegments() {
        return Collections.emptyList();
    }

    @Override
    public int getPort() {
        return -1;
    }

    @Override
    public String getQuery() {
        return null;
    }

    @Override
    public String getScheme() {
        return "content";
    }

    @Override
    public String getSchemeSpecificPart() {
        return "//test/";
    }

    @Override
    public String getUserInfo() {
        return null;
    }

    @Override
    public boolean isHierarchical() {
        return true;
    }

    @Override
    public boolean isRelative() {
        return false;
    }

    @Override
    public String toString() {
        return "content://test/";
    }

    @Override
    public int describeContents() {
        return 0;
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {}
}